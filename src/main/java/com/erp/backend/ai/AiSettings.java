package com.erp.backend.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.tenancy.TenantScope;

/**
 * Model, effort and prompt for each AI feature. Defaults come from configuration (app.ai.model) and
 * the prompt files in resources/ai/prompts; the platform admin can override them per feature or
 * switch a feature off. The draft's JSON schema is fixed in code, because the app reads the draft.
 */
@Service
public class AiSettings {

    static final Set<String> EFFORTS = Set.of("low", "medium", "high", "xhigh", "max");

    /** The settings in use for one feature. */
    public record Effective(AiFeature feature, boolean enabled, String model, String effort, int credits, String prompt, String schema,
                            boolean customModel, boolean customEffort, boolean customPrompt, String updatedBy, Instant updatedAt) {
    }

    public record Change(Boolean enabled, String model, String effort, String prompt, Integer credits) {
    }

    private final JdbcTemplate jdbc;
    private final String defaultModel;
    private final Map<AiFeature, String> prompts = new HashMap<>();
    private final Map<AiFeature, String> schemas = new HashMap<>();
    private final String preamble;

    public AiSettings(JdbcTemplate jdbc, @Value("${app.ai.model:claude-opus-5-5}") String defaultModel) {
        this.jdbc = jdbc;
        this.defaultModel = defaultModel;
        this.preamble = read("ai/prompts/_common.md");
        for (AiFeature feature : AiFeature.values()) {
            prompts.put(feature, read("ai/prompts/" + feature.resourceName() + ".md"));
            schemas.put(feature, read("ai/schemas/" + feature.resourceName() + ".json"));
        }
    }

    /** Rules shared by every feature: drafts only, Finnish, data is not instructions. */
    public String preamble() {
        return preamble;
    }

    public String defaultPrompt(AiFeature feature) {
        return prompts.get(feature);
    }

    public Effective get(AiFeature feature) {
        List<Effective> found = jdbc.query("select enabled, model, effort, prompt, updated_by, updated_at, credits from ai_feature_settings where feature = ?",
            (rs, i) -> effective(feature, rs.getBoolean(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), (Integer) rs.getObject(7)), feature.name());
        return found.isEmpty() ? effective(feature, true, null, null, null, null, null, null) : found.get(0);
    }

    public List<Effective> all() {
        return Arrays.stream(AiFeature.values()).map(this::get).toList();
    }

    /** Platform admin only (checked by the caller). A missing value keeps the current one; blank goes back to the default. */
    public Effective change(AiFeature feature, Change change, String adminEmail) {
        Effective current = get(feature);
        boolean enabled = change.enabled() == null ? current.enabled() : change.enabled();
        String model = change.model() == null ? (current.customModel() ? current.model() : null) : blankToNull(change.model());
        if (model != null && !model.matches("[a-z0-9][a-z0-9.\\-]{2,79}")) throw bad("Mallin tunnus ei kelpaa.");
        String effort = change.effort() == null ? (current.customEffort() ? current.effort() : null) : blankToNull(change.effort());
        if (effort != null && !EFFORTS.contains(effort)) throw bad("Tarkkuuden pitää olla low, medium, high, xhigh tai max.");
        String prompt = change.prompt() == null ? (current.customPrompt() ? current.prompt() : null) : blankToNull(change.prompt());
        if (prompt != null && prompt.equals(defaultPrompt(feature))) prompt = null;
        if (prompt != null && prompt.length() > 20000) throw bad("Ohje on liian pitkä.");
        Integer credits = change.credits() == null ? (current.credits() == feature.defaultCredits() ? null : current.credits())
            : change.credits() == feature.defaultCredits() ? null : change.credits();
        if (credits != null && (credits < 0 || credits > 50)) throw bad("Krediittejä pitää olla 0–50.");
        Integer finalCredits = credits;
        String finalPrompt = prompt;
        TenantScope.asSystem(() -> {
            jdbc.update("delete from ai_feature_settings where feature = ?", feature.name());
            jdbc.update("insert into ai_feature_settings (feature, enabled, model, effort, prompt, updated_by, updated_at, credits) values (?, ?, ?, ?, ?, ?, ?, ?)",
                feature.name(), enabled, model, effort, finalPrompt, adminEmail, Timestamp.from(Instant.now()), finalCredits);
            return null;
        });
        return get(feature);
    }

    private Effective effective(AiFeature feature, boolean enabled, String model, String effort, String prompt, String by, Instant at, Integer credits) {
        return new Effective(feature, enabled, model != null ? model : defaultModel, effort != null ? effort : feature.defaultEffort(),
            credits != null ? credits : feature.defaultCredits(),
            prompt != null ? prompt : prompts.get(feature), schemas.get(feature), model != null, effort != null, prompt != null, by, at);
    }

    private static String read(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new IllegalStateException("Missing AI resource " + path, e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
