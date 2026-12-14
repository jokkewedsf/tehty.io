package com.erp.backend.messages;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.services.AuditService;

/**
 * Short emails to a job's customer, sent from the job page: a visit confirmation, "we're on our way",
 * "the job is done", or free text. The app fills a ready text; the sender can edit it before sending.
 * Every message is kept on the job. Technicians can send them too (e.g. "on our way" from the site).
 */
@Service
public class CustomerMessages {

    public enum Kind { VISIT_CONFIRM, ON_THE_WAY, DONE, FREE }

    public record Draft(String kind, String recipient, String subject, String body) {
    }

    public record MessageView(Long id, String kind, String recipient, String subject, String body, String sentByName, Instant createdAt) {
        static MessageView of(CustomerMessageRows m) {
            return new MessageView(m.getId(), m.getKind(), m.getRecipient(), m.getSubject(), m.getBody(), m.getSentByName(), m.getCreatedAt());
        }
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d.M.yyyy", Locale.forLanguageTag("fi"));
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H.mm");

    private final CustomerMessageRepository messages;
    private final ProjectRepository projects;
    private final EmailOutbox email;
    private final AuditService audit;

    public CustomerMessages(CustomerMessageRepository messages, ProjectRepository projects, EmailOutbox email, AuditService audit) {
        this.messages = messages;
        this.projects = projects;
        this.email = email;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<MessageView> list(User user, long projectId) {
        project(user, projectId);
        return messages.findByProjectIdAndTenantIdOrderByCreatedAtDesc(projectId, user.getTenant().getId()).stream().map(MessageView::of).toList();
    }

    /** The ready text for a message kind; nothing is sent. */
    @Transactional(readOnly = true)
    public Draft draft(User user, long projectId, String kindName, Integer etaMinutes) {
        requireSender(user);
        Project project = project(user, projectId);
        Kind kind = kind(kindName);
        String company = user.getTenant().getName();
        String address = project.getSiteAddress() == null || project.getSiteAddress().isBlank() ? null : project.getSiteAddress().strip();
        String sign = "\n\nYstävällisin terveisin\n" + user.getFirstName() + " " + user.getLastName() + "\n" + company;
        String subject;
        String body;
        switch (kind) {
            case VISIT_CONFIRM -> {
                subject = "Käyntivahvistus: " + project.getName();
                String when = project.getScheduledStart() == null ? "[sovittu aika]"
                    : capitalize(DAY.format(project.getScheduledStart())) + " klo " + TIME.format(project.getScheduledStart())
                        + (project.getScheduledEnd() == null ? "" : "–" + TIME.format(project.getScheduledEnd()));
                body = "Hei,\n\nvahvistamme käynnin: " + when + (address == null ? "" : ", " + address) + ".\n"
                    + "Jos aika ei sovi, vastaattehan tähän viestiin." + sign;
            }
            case ON_THE_WAY -> {
                subject = "Olemme matkalla";
                String eta = etaMinutes == null || etaMinutes <= 0 ? "" : " Arvioitu saapuminen noin " + etaMinutes + " minuutin kuluttua.";
                body = "Hei,\n\n" + user.getFirstName() + " on matkalla" + (address == null ? "" : " kohteeseen " + address) + "." + eta + sign;
            }
            case DONE -> {
                subject = "Työ valmis: " + project.getName();
                body = "Hei,\n\ntyö \"" + project.getName() + "\" on valmis. Kiitos, että valitsitte " + company + ".\n"
                    + "Jos jotain jäi kysyttävää, vastaattehan tähän viestiin." + sign;
            }
            default -> {
                subject = project.getName();
                body = "Hei,\n\n" + sign;
            }
        }
        return new Draft(kind.name(), recipient(project), subject, body);
    }

    @Transactional
    public MessageView send(User user, long projectId, String kindName, String subject, String body) {
        requireSender(user);
        Project project = project(user, projectId);
        Kind kind = kind(kindName);
        String recipient = recipient(project);
        if (recipient == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole sähköpostiosoitetta. Lisää se asiakkaan tietoihin.");
        }
        if (subject == null || subject.isBlank() || subject.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Otsikko puuttuu tai on liian pitkä.");
        if (body == null || body.isBlank() || body.length() > 4000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Viesti puuttuu tai on liian pitkä (enintään 4000 merkkiä).");
        CustomerMessageRows message = new CustomerMessageRows();
        message.setTenantId(user.getTenant().getId());
        message.setProjectId(projectId);
        message.setKind(kind.name());
        message.setRecipient(recipient);
        message.setSubject(subject.strip());
        message.setBody(body.strip());
        message.setSentByName((user.getFirstName() + " " + user.getLastName()).strip());
        messages.save(message);
        email.queue(user.getTenant().getId(), "customer-message-" + message.getId(), recipient, message.getSubject(), message.getBody());
        audit.record("job.message", "Project", projectId, kind.name() + " → " + recipient);
        return MessageView.of(message);
    }

    private static String recipient(Project project) {
        String address = project.getCustomer() == null ? null : project.getCustomer().getEmail();
        return address == null || address.isBlank() ? null : address.strip();
    }

    private static Kind kind(String name) {
        try {
            return Kind.valueOf(name == null ? "" : name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon viestityyppi.");
        }
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private Project project(User user, long projectId) {
        return projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
    }

    private static void requireSender(User user) {
        if (user.getRole() == Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Lukuoikeudella ei voi lähettää viestejä.");
    }
}
