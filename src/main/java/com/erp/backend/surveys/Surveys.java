package com.erp.backend.surveys;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;

/**
 * Customer satisfaction after a job, Kenttä's own: the office sends the customer a link (by email to
 * the customer's address, or copies it); the customer gives 1–5 stars, how likely they would
 * recommend the company (0–10) and a comment. Results show on the job and in a company summary.
 */
@Service
public class Surveys {

    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private static final SecureRandom RANDOM = new SecureRandom();

    public record SurveyView(Long id, String sentTo, String createdByName, Instant createdAt, Integer score, Integer recommend, String comment, Instant answeredAt) {
        static SurveyView of(SurveyRows s) {
            return new SurveyView(s.getId(), s.getSentTo(), s.getCreatedByName(), s.getCreatedAt(), s.getScore(), s.getRecommend(), s.getComment(), s.getAnsweredAt());
        }
    }

    public record Created(String url, String sentTo) {
    }

    public record Summary(int sent, int answered, Double averageScore, Integer nps, List<Answer> latest) {
    }

    public record Answer(Long projectId, String jobCode, String jobName, int score, Integer recommend, String comment, Instant answeredAt) {
    }

    public record Page(String company, String jobName, boolean answered) {
    }

    private final SurveyRepository surveys;
    private final ProjectRepository projects;
    private final TenantRepository tenants;
    private final EmailOutbox email;
    private final AuditService audit;

    private final com.erp.backend.settings.CompanySettingsService settings;

    public Surveys(SurveyRepository surveys, ProjectRepository projects, TenantRepository tenants, EmailOutbox email, AuditService audit,
                   com.erp.backend.settings.CompanySettingsService settings) {
        this.settings = settings;
        this.surveys = surveys;
        this.projects = projects;
        this.tenants = tenants;
        this.email = email;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<SurveyView> forJob(User user, long projectId) {
        requireOffice(user);
        project(user, projectId);
        return surveys.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(SurveyView::of).toList();
    }

    /** A new survey link; with {@code send}, it is also emailed to the job's customer. */
    @Transactional
    public Created create(User user, long projectId, boolean send, String linkBase) {
        requireOffice(user);
        Project project = project(user, projectId);
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String recipient = send && project.getCustomer() != null ? project.getCustomer().getEmail() : null;
        if (send && (recipient == null || recipient.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole sähköpostiosoitetta. Kopioi linkki ja lähetä se itse.");
        }
        SurveyRows survey = new SurveyRows();
        survey.setTenantId(user.getTenant().getId());
        survey.setProjectId(projectId);
        survey.setTokenHash(hash(token));
        survey.setSentTo(recipient);
        survey.setCreatedByName((user.getFirstName() + " " + user.getLastName()).strip());
        surveys.save(survey);
        String url = linkBase + "/palaute/?t=" + token;
        if (recipient != null) {
            String company = user.getTenant().getName();
            email.queue(user.getTenant().getId(), "survey-" + survey.getId(), recipient, "Miten onnistuimme? " + project.getName(),
                "Hei,\n\nkiitos, että valitsitte " + company + ". Kertoisitteko, miten työ \"" + project.getName() + "\" onnistui? "
                    + "Kysely vie alle minuutin:\n\n" + url + "\n\nYstävällisin terveisin\n" + company);
        }
        audit.record("job.survey", "Project", projectId, recipient == null ? "link" : "email");
        return new Created(url, recipient);
    }

    @Transactional(readOnly = true)
    public Page page(String token) {
        SurveyRows survey = byToken(token);
        Project project = projects.findById(survey.getProjectId()).orElseThrow();
        Tenant tenant = tenants.findById(survey.getTenantId()).orElseThrow();
        return new Page(tenant.getName(), project.getName(), survey.getAnsweredAt() != null);
    }

    /** The customer's answer; a link answers once. */
    @Transactional
    /** Saves the answer; returns the company's review page when the customer was happy (4–5 stars), else null. */
    public String answer(String token, Integer score, Integer recommend, String comment) {
        SurveyRows survey = byToken(token);
        if (survey.getAnsweredAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Kiitos, vastauksesi on jo tallennettu.");
        if (score == null || score < 1 || score > 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse 1–5 tähteä.");
        if (recommend != null && (recommend < 0 || recommend > 10)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Suosittelu on 0–10.");
        if (comment != null && comment.length() > 2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kommentti on liian pitkä.");
        survey.setScore(score);
        survey.setRecommend(recommend);
        survey.setComment(comment == null || comment.isBlank() ? null : comment.strip());
        survey.setAnsweredAt(Instant.now());
        surveys.save(survey);
        webhookEvents.surveyAnswered(survey);
        return score >= 4 ? settings.get(survey.getTenantId()).reviews().reviewUrl() : null;
    }

    /** Sent and answered surveys, the average stars and the Net Promoter Score (promoters 9–10 minus detractors 0–6). */
    @Transactional(readOnly = true)
    public Summary summary(User user) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        List<SurveyRows> all = surveys.findByTenantIdOrderByCreatedAtDesc(tenantId);
        List<SurveyRows> answered = all.stream().filter((s) -> s.getAnsweredAt() != null).toList();
        Double average = answered.isEmpty() ? null : Math.round(answered.stream().mapToInt(SurveyRows::getScore).average().orElse(0) * 10) / 10.0;
        List<SurveyRows> rated = answered.stream().filter((s) -> s.getRecommend() != null).toList();
        Integer nps = rated.isEmpty() ? null : (int) Math.round(100.0 * (rated.stream().filter((s) -> s.getRecommend() >= 9).count()
            - rated.stream().filter((s) -> s.getRecommend() <= 6).count()) / rated.size());
        List<Answer> latest = answered.stream().sorted((a, b) -> b.getAnsweredAt().compareTo(a.getAnsweredAt())).limit(20).map((s) -> {
            Project p = projects.findByIdAndTenantId(s.getProjectId(), tenantId).orElse(null);
            return new Answer(s.getProjectId(), p == null ? null : p.getCode(), p == null ? null : p.getName(), s.getScore(), s.getRecommend(), s.getComment(), s.getAnsweredAt());
        }).toList();
        return new Summary(all.size(), answered.size(), average, nps, latest);
    }

    private SurveyRows byToken(String token) {
        return surveys.findByTokenHash(hash(token)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kyselyä ei löydy."));
    }

    private Project project(User user, long projectId) {
        return projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
    }

    private static void requireOffice(User user) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Asiakaspalaute näkyy toimistolle.");
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
