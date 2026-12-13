package com.erp.backend.ai;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.features.FeatureFlag;
import com.erp.backend.features.FeatureFlags;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Runs an AI feature: checks that AI is on and within the company's monthly limit, sends the
 * company's own data to the provider, checks the draft and logs the run with its tokens and cost.
 * Nothing is saved from a draft here: the person accepts it in the app, which then uses the normal
 * endpoints, and reports the decision back ({@link #decide}). Not transactional on purpose: no
 * database transaction stays open while the model works.
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ZoneId FINLAND = ZoneId.of("Europe/Helsinki");
    private static final long MAX_TOKENS = 16000;

    /** A draft for the person to review. */
    public record Draft(Long runId, String feature, JsonNode draft, Map<String, Object> links, String model, BigDecimal costEur, int credits) {
    }

    /** What the app needs to show AI buttons and the month's usage. */
    public record Status(boolean available, String reason, BigDecimal usedEur, BigDecimal limitEur, int runsThisMonth, AiCredits.Balance credits) {
    }

    public record RunView(Long id, String feature, String featureLabel, Long projectId, String userName, String model, String status,
                          String error, long inputTokens, long outputTokens, BigDecimal costEur, int credits, long durationMs, String decision,
                          String decidedBy, Instant createdAt) {
    }

    private final AiProvider provider;
    private final AiSettings settings;
    private final AiPricing pricing;
    private final FeatureFlags flags;
    private final TenantRepository tenants;
    private final JdbcTemplate jdbc;
    private final BigDecimal defaultLimitEur;
    private final BigDecimal demoLimitEur;
    private final ObjectMapper springJson;
    private final AiCredits credits;

    public AiService(List<AiProvider> providers, @Value("${app.ai.provider:claude}") String providerName, AiSettings settings,
                     AiPricing pricing, FeatureFlags flags, TenantRepository tenants, JdbcTemplate jdbc,
                     @Value("${app.ai.monthly-limit-eur:150}") BigDecimal defaultLimitEur,
                     @Value("${app.ai.demo-monthly-limit-eur:3}") BigDecimal demoLimitEur, ObjectMapper springJson,
                     AiCredits credits) {
        this.springJson = springJson;
        this.credits = credits;
        this.provider = providers.stream().filter((p) -> p.name().equals(providerName)).findFirst()
            .orElseThrow(() -> new IllegalStateException("Unknown app.ai.provider " + providerName));
        this.settings = settings;
        this.pricing = pricing;
        this.flags = flags;
        this.tenants = tenants;
        this.jdbc = jdbc;
        this.defaultLimitEur = defaultLimitEur;
        this.demoLimitEur = demoLimitEur;
    }

    public Status status(User user) {
        Long tenantId = user.getTenant().getId();
        BigDecimal limit = limitEur(tenantId);
        BigDecimal used = pricing.toEur(spentThisMonth(tenantId)).setScale(2, java.math.RoundingMode.HALF_UP);
        Integer runs = jdbc.queryForObject("select count(*) from ai_runs where tenant_id = ? and created_at >= ?", Integer.class,
            tenantId, monthStart());
        AiCredits.Balance balance = credits.balance(user.getTenant());
        String reason = !provider.configured() ? "Tekoälyä ei ole vielä otettu käyttöön palvelimella."
            : !Boolean.TRUE.equals(flags.forTenant(tenantId).get(FeatureFlag.AI_ASSISTANT.name())) ? "Tekoälyavustaja on poistettu käytöstä."
            : used.compareTo(limit) >= 0 ? "Tämän kuun tekoälykiintiö on käytetty."
            : balance.available() <= 0 ? "Tämän kuun tekoälyluonnokset on käytetty. Osta lisää kohdasta Asetukset > Paketti." : null;
        return new Status(reason == null, reason, used, limit, runs == null ? 0 : runs, balance);
    }

    /**
     * Runs a feature for a company user. {@code data} is the company's own data for the request
     * (built by AiFeatures from the user's tenant only); {@code notes} is what the person typed or dictated.
     */
    public Draft run(User user, AiFeature feature, Long projectId, AiFeatures.Prepared prepared, String notes, List<AiProvider.Attachment> uploads) {
        if (feature.officeOnly() && !user.getRole().seesOfficeData()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tämä on toimiston tehtävä.");
        }
        if (user.getRole() == com.erp.backend.enums.Role.READ_ONLY) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sinulla on lukuoikeus, joten et voi käyttää tekoälyä.");
        }
        Status status = status(user);
        if (!status.available()) {
            HttpStatus code = !provider.configured() ? HttpStatus.SERVICE_UNAVAILABLE
                : status.usedEur().compareTo(status.limitEur()) < 0 && status.credits().available() <= 0 ? HttpStatus.PAYMENT_REQUIRED
                : HttpStatus.TOO_MANY_REQUESTS;
            throw new ResponseStatusException(code, status.reason());
        }
        List<AiProvider.Attachment> attachments = new java.util.ArrayList<>(uploads);
        attachments.addAll(prepared.attachments());
        AiFeatures.checkAttachments(attachments);
        int cost = settings.get(feature).credits() + (feature.photosCostMore() && !attachments.isEmpty() ? 1 : 0);
        credits.check(user.getTenant(), cost);
        Draft draft = call(user.getTenant().getId(), user.getId(), name(user), feature, projectId, prepared.data(), notes, attachments, prepared.linker());
        // Charge first: the split between the month's credits, packs and top-up must not count this draft as already used.
        credits.charge(user.getTenant(), draft.runId(), cost, name(user));
        jdbc.update("update ai_runs set credits = ? where id = ?", cost, draft.runId());
        return new Draft(draft.runId(), draft.feature(), draft.draft(), draft.links(), draft.model(), draft.costEur(), cost);
    }

    /** Platform features (demo from company info): no company, no company limit. Caller checks the admin. */
    public Draft runForPlatform(String adminEmail, AiFeature feature, Object data, String notes) {
        if (!provider.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Tekoälyä ei ole vielä otettu käyttöön palvelimella.");
        return TenantScope.asSystem(() -> call(null, null, adminEmail, feature, null, data, notes, List.of(), (d) -> Map.of()));
    }

    private Draft call(Long tenantId, Long userId, String userName, AiFeature feature, Long projectId, Object data, String notes,
                       List<AiProvider.Attachment> attachments, java.util.function.Function<JsonNode, Map<String, Object>> linker) {
        AiSettings.Effective setting = settings.get(feature);
        if (!setting.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Tämä tekoälytoiminto ei ole käytössä.");
        String userText = "<data>\n" + toJson(data) + "\n</data>\n\n<notes>\n" + (notes == null ? "" : notes.strip()) + "\n</notes>\n\n"
            + "Kirjoita luonnos ohjeiden mukaan." + (attachments.isEmpty() ? "" : " Liitteitä on " + attachments.size() + ".");
        AiProvider.Request request = new AiProvider.Request(setting.model(), setting.effort(), settings.preamble() + "\n\n" + setting.prompt(),
            userText, attachments, setting.schema(), MAX_TOKENS);

        long started = System.currentTimeMillis();
        AiProvider.Response response;
        try {
            response = provider.complete(request);
        } catch (AiProvider.ProviderException e) {
            log.warn("AI call failed: feature={} tenant={}", feature, tenantId, e);
            record(tenantId, userId, userName, feature, projectId, setting.model(), "ERROR", e.getMessage(), null, null, started);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
        if (response.refused()) {
            record(tenantId, userId, userName, feature, projectId, response.model(), "REFUSED", null, response, null, started);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Tekoäly ei voinut tehdä tätä luonnosta. Kirjoita tiedot itse.");
        }
        JsonNode draft = null;
        String problem = response.truncated() ? "Luonnos jäi kesken." : null;
        if (problem == null) {
            try {
                draft = JSON.readTree(response.json());
                List<String> problems = AiSchemaCheck.problems(JSON.readTree(setting.schema()), draft);
                if (!problems.isEmpty()) problem = "Luonnos ei ollut odotetun muotoinen: " + String.join(", ", problems.subList(0, Math.min(3, problems.size())));
            } catch (Exception e) {
                problem = "Luonnos ei ollut luettavassa muodossa.";
            }
        }
        if (problem != null) {
            record(tenantId, userId, userName, feature, projectId, response.model(), "INVALID", problem, response, null, started);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, problem + " Yritä uudelleen.");
        }
        long id = record(tenantId, userId, userName, feature, projectId, response.model(), "OK", null, response, draft, started);
        long cost = pricing.costMicroUsd(response.model(), response.inputTokens(), response.outputTokens(), response.cacheReadTokens(), response.cacheWriteTokens());
        return new Draft(id, feature.name(), draft, linker.apply(draft), response.model(), pricing.toEur(cost), 0);
    }

    /** The person's decision on a draft: ACCEPTED, EDITED (accepted with changes) or REJECTED. */
    public void decide(User user, long runId, String decision) {
        if (!List.of("ACCEPTED", "EDITED", "REJECTED").contains(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Päätöksen pitää olla ACCEPTED, EDITED tai REJECTED.");
        }
        int updated = jdbc.update("update ai_runs set decision = ?, decided_by = ?, decided_at = ? where id = ? and tenant_id = ? and status = 'OK'",
            decision, name(user), Timestamp.from(Instant.now()), runId, user.getTenant().getId());
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Luonnosta ei löydy.");
    }

    /** A platform admin's decision on a platform draft (demo from company info). Caller runs in system scope. */
    public void decidePlatform(String adminEmail, long runId, String decision) {
        if (!List.of("ACCEPTED", "EDITED", "REJECTED").contains(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Päätöksen pitää olla ACCEPTED, EDITED tai REJECTED.");
        }
        int updated = jdbc.update("update ai_runs set decision = ?, decided_by = ?, decided_at = ? where id = ? and tenant_id is null and status = 'OK'",
            decision, adminEmail, Timestamp.from(Instant.now()), runId);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Luonnosta ei löydy.");
    }

    /** The company's AI log for the owner: newest first. */
    public List<RunView> runs(User user, int limit) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tekoälyloki näkyy vain toimistolle.");
        return jdbc.query("select id, feature, project_id, user_name, model, status, error, input_tokens, output_tokens, cost_micro_usd, duration_ms,"
            + " decision, decided_by, created_at, credits from ai_runs where tenant_id = ? order by created_at desc, id desc limit ?",
            (rs, i) -> new RunView(rs.getLong(1), rs.getString(2), label(rs.getString(2)), (Long) rs.getObject(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getLong(8), rs.getLong(9), pricing.toEur(rs.getLong(10)), rs.getInt(15), rs.getLong(11),
                rs.getString(12), rs.getString(13), rs.getTimestamp(14).toInstant()),
            user.getTenant().getId(), Math.max(1, Math.min(limit, 500)));
    }

    /** Per company this month, for the platform admin. Runs in system scope (caller). */
    public record CompanyUsage(Long tenantId, int runs, BigDecimal costEur, BigDecimal limitEur, int accepted, int rejected) {
    }

    public List<CompanyUsage> usageByCompany() {
        return jdbc.query("select tenant_id, count(*), coalesce(sum(cost_micro_usd), 0),"
            + " sum(case when decision in ('ACCEPTED', 'EDITED') then 1 else 0 end), sum(case when decision = 'REJECTED' then 1 else 0 end)"
            + " from ai_runs where created_at >= ? group by tenant_id order by 3 desc",
            (rs, i) -> {
                Long tenantId = (Long) rs.getObject(1);
                return new CompanyUsage(tenantId, rs.getInt(2), pricing.toEur(rs.getLong(3)), tenantId == null ? null : limitEur(tenantId),
                    rs.getInt(4), rs.getInt(5));
            }, monthStart());
    }

    public boolean providerConfigured() {
        return provider.configured();
    }

    public String providerName() {
        return provider.name();
    }

    BigDecimal limitEur(long tenantId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        if (tenant.getAiMonthlyLimitEur() != null) return tenant.getAiMonthlyLimitEur();
        return tenant.isDemo() ? demoLimitEur : defaultLimitEur;
    }

    private long spentThisMonth(long tenantId) {
        Long sum = jdbc.queryForObject("select coalesce(sum(cost_micro_usd), 0) from ai_runs where tenant_id = ? and created_at >= ?",
            Long.class, tenantId, monthStart());
        return sum == null ? 0 : sum;
    }

    private long record(Long tenantId, Long userId, String userName, AiFeature feature, Long projectId, String model, String status,
                        String error, AiProvider.Response response, JsonNode draft, long started) {
        long in = response == null ? 0 : response.inputTokens();
        long out = response == null ? 0 : response.outputTokens();
        long read = response == null ? 0 : response.cacheReadTokens();
        long write = response == null ? 0 : response.cacheWriteTokens();
        long cost = response == null ? 0 : pricing.costMicroUsd(model, in, out, read, write);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update((connection) -> {
            var statement = connection.prepareStatement("insert into ai_runs (tenant_id, user_id, user_name, feature, project_id, provider, model, status,"
                + " error, input_tokens, output_tokens, cache_read_tokens, cache_write_tokens, cost_micro_usd, duration_ms, output_json, created_at, credits)"
                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)", new String[] {"id"});
            statement.setObject(1, tenantId);
            statement.setObject(2, userId);
            statement.setString(3, userName);
            statement.setString(4, feature.name());
            statement.setObject(5, projectId);
            statement.setString(6, provider.name());
            statement.setString(7, model);
            statement.setString(8, status);
            statement.setString(9, error == null ? null : error.substring(0, Math.min(500, error.length())));
            statement.setLong(10, in);
            statement.setLong(11, out);
            statement.setLong(12, read);
            statement.setLong(13, write);
            statement.setLong(14, cost);
            statement.setLong(15, System.currentTimeMillis() - started);
            statement.setString(16, draft == null ? null : draft.toString());
            statement.setTimestamp(17, Timestamp.from(Instant.now()));
            return statement;
        }, keys);
        log.info("AI run feature={} tenant={} status={} model={} in={} out={} costMicroUsd={}", feature, tenantId, status, model, in, out, cost);
        return keys.getKey().longValue();
    }

    private static Timestamp monthStart() {
        return Timestamp.from(LocalDate.now(FINLAND).withDayOfMonth(1).atStartOfDay(FINLAND).toInstant());
    }

    /** Spring's mapper, so dates are written as 2026-12-13 like in the API. */
    private String toJson(Object data) {
        try {
            return data == null ? "{}" : springJson.writerWithDefaultPrettyPrinter().writeValueAsString(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String label(String feature) {
        try {
            return AiFeature.valueOf(feature).label();
        } catch (IllegalArgumentException e) {
            return feature;
        }
    }

    private static String name(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getEmail() : full;
    }

    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] != null) map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
