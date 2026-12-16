package com.erp.backend.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.ai.AiCredits;
import com.erp.backend.ai.AiPricing;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantScope;

/**
 * The company's plan, users and AI credits, what its next invoice will hold, and for the platform
 * each company's monthly billing and margin. Payments are collected from this (by invoice for now;
 * a card payment provider plugs in here later).
 */
@Service
public class BillingService {

    private static final ZoneId FINLAND = ZoneId.of("Europe/Helsinki");

    public record PlanView(String key, String label, BigDecimal monthlyPrice, BigDecimal yearlyMonthlyPrice, int includedUsers, BigDecimal extraUserPrice,
                           int aiCredits, int storageGb, List<String> features, boolean selfService, BigDecimal setupFee) {
        static PlanView of(Plan p) {
            return new PlanView(p.name(), p.label(), p.price("MONTHLY"), p.price("YEARLY"), p.includedUsers(), p.extraUserPrice(), p.aiCredits(),
                p.storageGb(), p.features().stream().map(Plan.Feature::name).toList(), p.selfService(), p.setupFee());
        }
    }

    public record Line(String description, BigDecimal amount) {
    }

    public record Summary(String plan, String planLabel, String interval, boolean trialExpired, Instant trialEndsAt, int users, int includedUsers,
                          List<String> features, AiCredits.Balance ai, BigDecimal aiPackPrice, int aiPackCredits, BigDecimal aiTopupPricePerCredit,
                          List<Line> nextInvoice, BigDecimal nextInvoiceTotal, List<PlanView> plans, boolean canChange) {
    }

    public record CompanyMonth(Long tenantId, String company, String plan, String interval, int users, BigDecimal planFee, BigDecimal extraUsers,
                               BigDecimal aiPacks, BigDecimal aiTopups, BigDecimal total, BigDecimal aiCost, BigDecimal margin) {
    }

    private final TenantRepository tenants;
    private final Plans plans;
    private final AiCredits credits;
    private final AiPricing pricing;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public BillingService(TenantRepository tenants, Plans plans, AiCredits credits, AiPricing pricing, JdbcTemplate jdbc, AuditService audit) {
        this.tenants = tenants;
        this.plans = plans;
        this.credits = credits;
        this.pricing = pricing;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Summary summary(User user) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Paketti näkyy vain toimistolle.");
        Tenant tenant = tenants.findById(user.getTenant().getId()).orElseThrow();
        Plans.State state = plans.of(tenant);
        int users = users(tenant.getId());
        YearMonth month = YearMonth.now(FINLAND);
        List<Line> lines = lines(tenant, state.plan(), users, month);
        BigDecimal total = lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<PlanView> catalogue = Arrays.stream(Plan.values()).filter(Plan::paid).map(PlanView::of).toList();
        return new Summary(state.plan().name(), state.label(), tenant.getBillingInterval(), state.trialExpired(), state.trialEndsAt(), users,
            state.plan().includedUsers(), state.trialExpired() ? List.of() : state.plan().features().stream().map(Plan.Feature::name).toList(),
            credits.balance(tenant), Plan.AI_PACK_PRICE, Plan.AI_PACK_CREDITS, Plan.AI_TOPUP_PRICE_PER_CREDIT, lines, total, catalogue,
            user.getRole() == Role.OWNER && !tenant.isDemo());
    }

    /** The owner chooses a paid plan; it is billed from this month on. */
    @Transactional
    public Summary changePlan(User user, String planKey, String interval) {
        requireOwner(user);
        Plan plan = Plan.of(planKey);
        if (!plan.paid() || !plan.name().equals(planKey)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse Perus, Pro tai Yritys.");
        if (!plan.selfService()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, plan.label() + " -paketti sovitaan myynnin kanssa, koska se sisältää oman palvelimen käyttöönoton. Ota yhteyttä, niin teemme tarjouksen.");
        }
        if (interval != null && !interval.equals("MONTHLY") && !interval.equals("YEARLY")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Laskutus kuukausittain tai vuosittain.");
        Tenant tenant = tenants.findById(user.getTenant().getId()).orElseThrow();
        String before = tenant.getPlan();
        tenant.setPlan(plan.name());
        if (interval != null) tenant.setBillingInterval(interval);
        tenant.setPlanChangedAt(Instant.now());
        tenants.save(tenant);
        audit.record("PLAN_CHANGED", "Tenant", tenant.getId(), before + " -> " + plan.name() + " " + tenant.getBillingInterval());
        return summary(user);
    }

    @Transactional
    public Summary buyAiPack(User user) {
        requireOwner(user);
        Tenant tenant = tenants.findById(user.getTenant().getId()).orElseThrow();
        if (plans.of(tenant).trialExpired() || plans.of(tenant).plan() == Plan.TRIAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse ensin paketti; lisäluonnokset ostetaan paketin päälle.");
        }
        credits.buyPack(tenant, name(user));
        audit.record("AI_PACK_BOUGHT", "Tenant", tenant.getId(), Plan.AI_PACK_CREDITS + " credits, " + Plan.AI_PACK_PRICE + " EUR");
        return summary(user);
    }

    @Transactional
    public Summary setTopup(User user, boolean enabled, BigDecimal ceilingEur) {
        requireOwner(user);
        if (enabled && (ceilingEur == null || ceilingEur.signum() <= 0 || ceilingEur.compareTo(BigDecimal.valueOf(1000)) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Anna kuukauden enimmäissumma 1–1000 €.");
        }
        Tenant tenant = tenants.findById(user.getTenant().getId()).orElseThrow();
        tenant.setAiTopupEnabled(enabled);
        tenant.setAiTopupCeilingEur(enabled ? ceilingEur.setScale(2, RoundingMode.HALF_UP) : tenant.getAiTopupCeilingEur());
        tenants.save(tenant);
        audit.record("AI_TOPUP_CHANGED", "Tenant", tenant.getId(), "enabled=" + enabled + " ceiling=" + ceilingEur);
        return summary(user);
    }

    /** Platform admin: sets a company's plan (for example a negotiated deal or a longer trial). */
    @Transactional
    public void setPlanByPlatform(long tenantId, String planKey, Instant trialEndsAt) {
        Plan plan;
        try {
            plan = Plan.valueOf(planKey);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon paketti.");
        }
        if (plan == Plan.DEMO) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Demo-paketti on vain demoyrityksille.");
        Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Yritystä ei löydy."));
        tenant.setPlan(plan.name());
        if (plan == Plan.TRIAL) tenant.setTrialEndsAt(trialEndsAt);
        tenant.setPlanChangedAt(Instant.now());
        tenants.save(tenant);
        audit.recordPlatform(tenantId, "PLAN_SET", "Tenant", tenantId, plan.name() + (trialEndsAt == null ? "" : " trial until " + trialEndsAt));
    }

    /** Platform admin: each paying company's billing for a month, with AI cost and margin. Runs in system scope. */
    public List<CompanyMonth> month(YearMonth month) {
        return TenantScope.asSystem(() -> {
            List<CompanyMonth> rows = new ArrayList<>();
            for (Tenant tenant : tenants.findAll()) {
                if (tenant.isDemo() || tenant.getStatus() == Tenant.Status.DELETED) continue;
                Plans.State state = plans.of(tenant);
                int users = users(tenant.getId());
                List<Line> lines = lines(tenant, state.plan(), users, month);
                BigDecimal planFee = amount(lines, "Paketti");
                BigDecimal extra = amount(lines, "Lisäkäyttäjät");
                BigDecimal packs = amount(lines, "Tekoälyn lisäpaketit");
                BigDecimal topups = amount(lines, "Tekoälyn automaattinen lisäys");
                BigDecimal total = planFee.add(extra).add(packs).add(topups);
                Long micro = jdbc.queryForObject("select coalesce(sum(cost_micro_usd), 0) from ai_runs where tenant_id = ? and created_at >= ? and created_at < ?",
                    Long.class, tenant.getId(), start(month), start(month.plusMonths(1)));
                BigDecimal aiCost = pricing.toEur(micro == null ? 0 : micro).setScale(2, RoundingMode.HALF_UP);
                rows.add(new CompanyMonth(tenant.getId(), tenant.getName(), state.label(), tenant.getBillingInterval(), users, planFee, extra, packs, topups,
                    total, aiCost, total.subtract(aiCost)));
            }
            rows.sort((a, b) -> b.total().compareTo(a.total()));
            return rows;
        });
    }

    public static String csv(List<CompanyMonth> rows) {
        StringBuilder out = new StringBuilder("﻿Yritys;Paketti;Laskutus;Käyttäjät;Paketti €;Lisäkäyttäjät €;AI-paketit €;AI-lisäys €;Yhteensä €;AI-kulu €;Kate €\r\n");
        for (CompanyMonth r : rows) {
            out.append(String.join(";", cell(r.company()), r.plan(), r.interval(), String.valueOf(r.users()), fi(r.planFee()), fi(r.extraUsers()),
                fi(r.aiPacks()), fi(r.aiTopups()), fi(r.total()), fi(r.aiCost()), fi(r.margin()))).append("\r\n");
        }
        return out.toString();
    }

    private List<Line> lines(Tenant tenant, Plan plan, int users, YearMonth month) {
        List<Line> lines = new ArrayList<>();
        if (plan.paid()) {
            lines.add(new Line("Paketti " + plan.label() + ("YEARLY".equals(tenant.getBillingInterval()) ? " (vuosilaskutus)" : ""), plan.price(tenant.getBillingInterval())));
            int extra = Math.max(0, users - plan.includedUsers());
            if (extra > 0) lines.add(new Line("Lisäkäyttäjät " + extra + " × " + plan.extraUserPrice() + " €", plan.extraUserPrice().multiply(BigDecimal.valueOf(extra))));
        }
        BigDecimal packs = ledger(tenant.getId(), "PACK", month);
        if (packs.signum() > 0) lines.add(new Line("Tekoälyn lisäpaketit", packs));
        BigDecimal topups = ledger(tenant.getId(), "TOPUP", month);
        if (topups.signum() > 0) lines.add(new Line("Tekoälyn automaattinen lisäys", topups));
        return lines;
    }

    private BigDecimal ledger(long tenantId, String kind, YearMonth month) {
        BigDecimal value = jdbc.queryForObject("select coalesce(sum(amount_eur), 0) from ai_credit_ledger where tenant_id = ? and kind = ? and created_at >= ? and created_at < ?",
            BigDecimal.class, tenantId, kind, start(month), start(month.plusMonths(1)));
        return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    private int users(long tenantId) {
        // Read-only users (the bookkeeper, Kirjanpitäjä) are free, so accounting firms can be invited without a cost.
        Integer count = jdbc.queryForObject("select count(*) from users where tenant_id = ? and active = true and role <> 'READ_ONLY'", Integer.class, tenantId);
        return count == null ? 0 : count;
    }

    private static BigDecimal amount(List<Line> lines, String prefix) {
        return lines.stream().filter((l) -> l.description().startsWith(prefix)).map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static Timestamp start(YearMonth month) {
        return Timestamp.from(month.atDay(1).atStartOfDay(FINLAND).toInstant());
    }

    private static String fi(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static String cell(String text) {
        String safe = text == null ? "" : text.replace("\"", "\"\"");
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
        return "\"" + safe + "\"";
    }

    private static void requireOwner(User user) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Pakettia voi muuttaa vain omistaja.");
        if (user.getTenant().isDemo()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Demossa pakettia ei voi vaihtaa.");
    }

    private static String name(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getEmail() : full;
    }
}
