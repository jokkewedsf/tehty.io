package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.clock.WorkClockRepository;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Työaikakello: start, switch, pause and stop with the day's extras, as in Jobi. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class WorkClockTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private WorkClockRepository clocks;

    @Test
    void startSwitchPauseAndStopMakeEntriesAndClaims() throws Exception {
        String owner = signUp();
        JsonNode types = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner));
        long install = types.get(0).get("id").asLong();
        long travel = types.get(1).get("id").asLong();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Kello", "clientName", "As Oy Oskarintie"), owner)).get("id").asLong();
        long limited = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Rajattu", "clientName", "X",
            "details", Map.of("allowedWorkTypes", List.of(install))), owner)).get("id").asLong();

        assertThat(json(call(HttpMethod.GET, "/api/v1/clock", null, owner)).get("running").asBoolean()).isFalse();
        call(HttpMethod.POST, "/api/v1/clock/start", Map.of("workTypeId", install), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/clock/start", Map.of("projectId", limited, "workTypeId", travel), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/clock/stop", Map.of("description", "x"), owner).andExpect(status().isConflict());
        JsonNode running = json(call(HttpMethod.POST, "/api/v1/clock/start", Map.of("projectId", job, "workTypeId", travel), owner).andExpect(status().isOk()));
        assertThat(running.get("running").asBoolean()).isTrue();
        assertThat(running.get("projectName").asText()).isEqualTo("Kello");
        call(HttpMethod.POST, "/api/v1/clock/start", Map.of("projectId", job, "workTypeId", travel), owner).andExpect(status().isConflict());

        // An hour of travel, then switch to installing.
        moveStart(owner, 60, 0);
        call(HttpMethod.POST, "/api/v1/clock/switch", Map.of("projectId", job, "workTypeId", install), owner).andExpect(status().isBadRequest());
        JsonNode switched = json(call(HttpMethod.POST, "/api/v1/clock/switch", Map.of("description", "Ajo työmaalle", "projectId", job, "workTypeId", install), owner)
            .andExpect(status().isOk()));
        assertThat(switched.get("hours").decimalValue()).isEqualByComparingTo("1");
        assertThat(switched.get("clock").get("workTypeId").asLong()).isEqualTo(install);

        // Pause and resume: 20 minutes of pause on three hours of work.
        assertThat(json(call(HttpMethod.POST, "/api/v1/clock/pause", null, owner)).get("pausedSince").isNull()).isFalse();
        moveStart(owner, 180, 20);
        assertThat(json(call(HttpMethod.POST, "/api/v1/clock/resume", null, owner)).get("pausedMinutes").asInt()).isEqualTo(20);

        // Stop with a 30-minute lunch, kilometres and a meal allowance: 3 h − 20 min − 30 min.
        call(HttpMethod.POST, "/api/v1/clock/stop", Map.of("lunchMinutes", 30), owner).andExpect(status().isBadRequest());
        JsonNode stopped = json(call(HttpMethod.POST, "/api/v1/clock/stop", Map.of("description", "Ulkoyksikön asennus", "lunchMinutes", 30,
            "extras", List.of(Map.of("kind", "KM", "quantity", 42, "route", "Varasto – Oskarintie – Varasto"), Map.of("kind", "MEAL"))), owner)
            .andExpect(status().isOk()));
        assertThat(stopped.get("hours").decimalValue()).isEqualByComparingTo("2.17");
        assertThat(stopped.get("claims").asInt()).isEqualTo(2);
        assertThat(stopped.get("clock").get("running").asBoolean()).isFalse();
        JsonNode hours = json(call(HttpMethod.GET, "/api/v1/timesheets/project/" + job, null, owner));
        assertThat(hours.toString()).contains("Ajo työmaalle", "Ulkoyksikön asennus");
        String today = ZonedDateTime.now(ZoneId.of("Europe/Helsinki")).toLocalDate().toString();
        JsonNode claims = json(call(HttpMethod.GET, "/api/v1/workforce/expenses?from=" + today + "&to=" + today, null, owner));
        assertThat(claims.toString()).contains("\"kind\":\"KM\"", "\"kind\":\"MEAL\"", "Varasto – Oskarintie – Varasto");
    }

    @Autowired private com.erp.backend.clock.ClockReminder reminder;

    @Test
    void offlineTimesBillableKilometresAndReminder() throws Exception {
        String owner = signUp();
        long type = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Offline", "clientName", "X"), owner)).get("id").asLong();
        // A start queued on a phone without a connection keeps the phone's time; a time in the future is refused.
        call(HttpMethod.POST, "/api/v1/clock/start", Map.of("projectId", job, "workTypeId", type, "at", Instant.now().plusSeconds(3600).toString()), owner)
            .andExpect(status().isBadRequest());
        Instant started = ZonedDateTime.now(ZoneId.of("Europe/Helsinki")).toLocalDate().atStartOfDay(ZoneId.of("Europe/Helsinki")).toInstant()
            .plusSeconds(60).isAfter(Instant.now().minusSeconds(3 * 3600)) ? Instant.now().minusSeconds(60) : Instant.now().minusSeconds(3 * 3600);
        JsonNode running = json(call(HttpMethod.POST, "/api/v1/clock/start", Map.of("projectId", job, "workTypeId", type, "at", started.toString()), owner)
            .andExpect(status().isOk()));
        assertThat(Instant.parse(running.get("startedAt").asText())).isEqualTo(started.truncatedTo(ChronoUnit.SECONDS));

        // The reminder goes to clocks running over ten hours, once.
        TenantScope.asSystem(() -> {
            var row = clocks.findAll().stream().filter((r) -> r.getProjectId().equals(job)).findFirst().orElseThrow();
            row.setStartedAt(Instant.now().minusSeconds(11 * 3600));
            return clocks.save(row);
        });
        reminder.remindForgotten();
        assertThat(TenantScope.asSystem(() -> clocks.findAll().stream().filter((r) -> r.getProjectId().equals(job)).findFirst().orElseThrow().getRemindedAt())).isNotNull();
        moveStart(owner, 120, 0);

        // Kilometres billed to the customer become an approved extra-work row (km × price).
        call(HttpMethod.POST, "/api/v1/clock/stop", Map.of("description", "Huolto", "extras",
            List.of(Map.of("kind", "KM", "quantity", 30, "route", "A – B", "billable", true, "billPrice", 50))), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/clock/stop", Map.of("description", "Huolto", "extras",
            List.of(Map.of("kind", "KM", "quantity", 30, "route", "A – B", "billable", true, "billPrice", 0.8))), owner).andExpect(status().isOk());
        JsonNode extras = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/extra-works", null, owner));
        assertThat(extras.toString()).contains("Kilometrit 30 km", "\"status\":\"APPROVED\"");
        assertThat(extras.get(0).get("amount").decimalValue()).isEqualByComparingTo("24");
    }

    @Test
    void contractValueIsTheFixedPriceAndExportCarriesTrackingCodes() throws Exception {
        String owner = signUp();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Urakka", "clientName", "X",
            "details", Map.of("contractValue", 15000, "trackingCodes", List.of(Map.of("name", "Kustannuspaikka", "value", "120")))), owner)).get("id").asLong();
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/billing", Map.of("mode", "FIXED_PRICE"), owner).andExpect(status().isOk());
        JsonNode economy = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/economy", null, owner).andExpect(status().isOk()));
        assertThat(economy.get("value").decimalValue()).isEqualByComparingTo("15000");
        String today = java.time.LocalDate.now().toString();
        String csv = new String(call(HttpMethod.GET, "/api/v1/exports/accounting.csv?from=" + today + "&to=" + today, null, owner)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).contains("Viite;Työ;Seurantakoodit");
    }

    /** Moves the running clock's start (and a running pause) back, as if that much time had passed. */
    private void moveStart(String token, int minutesAgo, int pausedMinutesAgo) throws Exception {
        JsonNode me = json(call(HttpMethod.GET, "/api/v1/clock", null, token));
        assertThat(me.get("running").asBoolean()).isTrue();
        TenantScope.asSystem(() -> {
            var row = clocks.findAll().stream().filter((r) -> r.getProjectId().equals(me.get("projectId").asLong())).findFirst().orElseThrow();
            Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            // Keep the start on today's date so the entry stays on one day.
            ZonedDateTime local = ZonedDateTime.ofInstant(now.minus(minutesAgo, ChronoUnit.MINUTES), ZoneId.of("Europe/Helsinki"));
            if (!local.toLocalDate().equals(ZonedDateTime.now(ZoneId.of("Europe/Helsinki")).toLocalDate())) {
                local = ZonedDateTime.now(ZoneId.of("Europe/Helsinki")).with(LocalTime.MIDNIGHT);
            }
            row.setStartedAt(local.toInstant());
            if (row.getPauseStartedAt() != null) row.setPauseStartedAt(now.minus(pausedMinutesAgo, ChronoUnit.MINUTES));
            return clocks.save(row);
        });
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kello " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kello-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }
}
