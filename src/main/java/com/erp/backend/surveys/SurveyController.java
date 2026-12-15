package com.erp.backend.surveys;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;
import com.erp.backend.tenancy.TenantAddresses;

/** Surveys for the office under /api/projects/{id}/surveys and /api/surveys; the customer's page under /api/portal/surveys. */
@RestController
public class SurveyController {

    private final Surveys surveys;
    private final CurrentTenant currentTenant;
    private final TenantAddresses addresses;

    public SurveyController(Surveys surveys, CurrentTenant currentTenant, TenantAddresses addresses) {
        this.surveys = surveys;
        this.currentTenant = currentTenant;
        this.addresses = addresses;
    }

    @GetMapping("/api/projects/{projectId}/surveys")
    public List<Surveys.SurveyView> forJob(@PathVariable long projectId) {
        return surveys.forJob(currentTenant.requireUser(), projectId);
    }

    public record NewSurvey(boolean send) {
    }

    @PostMapping("/api/projects/{projectId}/surveys")
    @ResponseStatus(HttpStatus.CREATED)
    public Surveys.Created create(@PathVariable long projectId, @RequestBody(required = false) NewSurvey body) {
        User user = currentTenant.requireUser();
        return surveys.create(user, projectId, body != null && body.send(), addresses.linkBase(user.getTenant()));
    }

    @GetMapping("/api/surveys/summary")
    public Surveys.Summary summary() {
        return surveys.summary(currentTenant.requireUser());
    }

    @GetMapping("/api/portal/surveys/{token}")
    public Surveys.Page page(@PathVariable String token) {
        return surveys.page(token);
    }

    public record Answer(Integer score, Integer recommend, String comment) {
    }

    @PostMapping("/api/portal/surveys/{token}")
    public Map<String, String> answer(@PathVariable String token, @RequestBody Answer answer) {
        String reviewUrl = surveys.answer(token, answer.score(), answer.recommend(), answer.comment());
        return reviewUrl == null ? Map.of("message", "Kiitos palautteesta!")
            : Map.of("message", "Kiitos palautteesta! Kertoisitko kokemuksestasi myös muille?", "reviewUrl", reviewUrl);
    }
}
