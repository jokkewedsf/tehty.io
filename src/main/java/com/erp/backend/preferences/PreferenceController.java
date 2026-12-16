package com.erp.backend.preferences;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * A person's own view choices, such as which parts of a job page they see and in which order.
 * Only the signed-in person reads and writes their own; the value is small JSON the app owns.
 */
@RestController
public class PreferenceController {

    /** The view choices the app stores; anything else is refused. */
    static final Set<String> KEYS = Set.of("job-view");
    static final int MAX_LENGTH = 4000;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PreferenceController(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @GetMapping("/api/me/preferences/{key}")
    public Map<String, Object> read(@AuthenticationPrincipal User user, @PathVariable String key) throws JsonProcessingException {
        check(key);
        List<String> rows = jdbc.queryForList("select pref_value from user_preferences where user_id = ? and pref_key = ?", String.class, user.getId(), key);
        Map<String, Object> result = new HashMap<>();
        result.put("value", rows.isEmpty() ? null : json.readTree(rows.get(0)));
        return result;
    }

    @PutMapping("/api/me/preferences/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void write(@AuthenticationPrincipal User user, @PathVariable String key, @RequestBody JsonNode value) throws JsonProcessingException {
        check(key);
        if (value == null || !value.isObject()) {
            throw new IllegalArgumentException("Valinnat puuttuvat");
        }
        String text = json.writeValueAsString(value);
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Valinnat ovat liian pitkät");
        }
        int updated = jdbc.update("update user_preferences set pref_value = ?, updated_at = ? where user_id = ? and pref_key = ?",
            text, Timestamp.from(Instant.now()), user.getId(), key);
        if (updated == 0) {
            jdbc.update("insert into user_preferences (tenant_id, user_id, pref_key, pref_value, updated_at) values (?, ?, ?, ?, ?)",
                user.getTenant().getId(), user.getId(), key, text, Timestamp.from(Instant.now()));
        }
    }

    @DeleteMapping("/api/me/preferences/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@AuthenticationPrincipal User user, @PathVariable String key) {
        check(key);
        jdbc.update("delete from user_preferences where user_id = ? and pref_key = ?", user.getId(), key);
    }

    private static void check(String key) {
        if (!KEYS.contains(key)) {
            throw new IllegalArgumentException("Tuntematon valinta");
        }
    }
}
