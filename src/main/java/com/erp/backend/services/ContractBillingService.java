package com.erp.backend.services;

import com.erp.backend.entities.ExtraWork;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectInstalment;
import com.erp.backend.entities.User;
import com.erp.backend.enums.BillingMode;
import com.erp.backend.enums.ExtraWorkStatus;
import com.erp.backend.repositories.ExtraWorkRepository;
import com.erp.backend.repositories.ProjectInstalmentRepository;
import com.erp.backend.repositories.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/**
 * How a job is billed: its billing mode, the payment schedule of a fixed-price job (maksuerätaulukko),
 * and extra work (lisätyöt) that the customer approves before it is billed.
 */
@Service
public class ContractBillingService {

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.push.PushService push;


    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProjectRepository projectRepository;
    private final ProjectInstalmentRepository instalmentRepository;
    private final ExtraWorkRepository extraWorkRepository;

    public ContractBillingService(ProjectRepository projectRepository,
                                  ProjectInstalmentRepository instalmentRepository,
                                  ExtraWorkRepository extraWorkRepository) {
        this.projectRepository = projectRepository;
        this.instalmentRepository = instalmentRepository;
        this.extraWorkRepository = extraWorkRepository;
    }

    @Transactional
    public Project setMode(Long tenantId, Long projectId, BillingMode mode, Integer workSharePercent) {
        Project project = requireProject(tenantId, projectId);
        if (mode == null) throw new IllegalArgumentException("Valitse laskutustapa");
        if (workSharePercent != null && (workSharePercent < 0 || workSharePercent > 100)) {
            throw new IllegalArgumentException("Työn osuuden on oltava 0–100 %");
        }
        boolean invoiced = instalmentRepository.findByProject(projectId, tenantId).stream().anyMatch(item -> item.getInvoice() != null);
        if (mode == BillingMode.TIME_AND_MATERIAL && invoiced) {
            throw new IllegalStateException("Urakan maksueriä on jo laskutettu, joten laskutustapaa ei voi vaihtaa");
        }
        project.setBillingMode(mode);
        project.setWorkSharePercent(workSharePercent);
        return project;
    }

    // Payment schedule

    @Transactional(readOnly = true)
    public List<ProjectInstalment> instalments(Long tenantId, Long projectId) {
        requireProject(tenantId, projectId);
        return instalmentRepository.findByProject(projectId, tenantId);
    }

    @Transactional
    public ProjectInstalment addInstalment(Long tenantId, Long projectId, String name, BigDecimal amount, LocalDate plannedDate) {
        Project project = requireProject(tenantId, projectId);
        if (project.getBillingMode() != BillingMode.FIXED_PRICE) {
            throw new IllegalStateException("Maksuerätaulukko kuuluu urakkaan. Vaihda työn laskutustavaksi urakka.");
        }
        ProjectInstalment instalment = new ProjectInstalment();
        instalment.setTenant(project.getTenant());
        instalment.setProject(project);
        instalment.setPosition(instalmentRepository.findByProject(projectId, tenantId).size() + 1);
        instalment.setCreatedAt(LocalDateTime.now());
        applyInstalment(instalment, name, amount, plannedDate);
        return instalmentRepository.save(instalment);
    }

    @Transactional
    public ProjectInstalment updateInstalment(Long tenantId, Long projectId, Long instalmentId, String name, BigDecimal amount, LocalDate plannedDate) {
        ProjectInstalment instalment = requireInstalment(tenantId, projectId, instalmentId);
        if (instalment.getInvoice() != null) throw new IllegalStateException("Laskutettua maksuerää ei voi muuttaa");
        applyInstalment(instalment, name, amount, plannedDate);
        return instalment;
    }

    @Transactional
    public void deleteInstalment(Long tenantId, Long projectId, Long instalmentId) {
        ProjectInstalment instalment = requireInstalment(tenantId, projectId, instalmentId);
        if (instalment.getInvoice() != null) throw new IllegalStateException("Laskutettua maksuerää ei voi poistaa");
        instalmentRepository.delete(instalment);
        List<ProjectInstalment> rest = instalmentRepository.findByProject(projectId, tenantId);
        for (int i = 0; i < rest.size(); i++) rest.get(i).setPosition(i + 1);
    }

    // Extra work

    @Transactional(readOnly = true)
    public List<ExtraWork> extraWorks(Long tenantId, Long projectId) {
        requireProject(tenantId, projectId);
        return extraWorkRepository.findByProject(projectId, tenantId);
    }

    /** Anyone on the job can record extra work; the office prices it if the worker did not. */
    @Transactional
    public ExtraWork addExtraWork(Long tenantId, Long projectId, User author, String title, String description,
                                  BigDecimal amount, Integer workSharePercent) {
        Project project = requireProject(tenantId, projectId);
        ExtraWork work = new ExtraWork();
        work.setTenant(project.getTenant());
        work.setProject(project);
        work.setCreatedBy(author);
        work.setCreatedAt(LocalDateTime.now());
        applyExtraWork(work, title, description, amount, workSharePercent);
        return extraWorkRepository.save(work);
    }

    @Transactional
    public ExtraWork updateExtraWork(Long tenantId, Long projectId, Long workId, String title, String description,
                                     BigDecimal amount, Integer workSharePercent) {
        ExtraWork work = requireExtraWork(tenantId, projectId, workId);
        if (work.getStatus() != ExtraWorkStatus.PENDING) {
            throw new IllegalStateException("Asiakas on jo vastannut lisätyöhön, joten sitä ei voi muuttaa");
        }
        applyExtraWork(work, title, description, amount, workSharePercent);
        work.setApprovalToken(null);
        return work;
    }

    @Transactional
    public void deleteExtraWork(Long tenantId, Long projectId, Long workId) {
        ExtraWork work = requireExtraWork(tenantId, projectId, workId);
        if (work.getInvoice() != null) throw new IllegalStateException("Laskutettua lisätyötä ei voi poistaa");
        extraWorkRepository.delete(work);
    }

    /** A link token for the customer's approval page. A new one replaces any earlier link. */
    @Transactional
    public ExtraWork shareExtraWork(Long tenantId, Long projectId, Long workId) {
        ExtraWork work = requireExtraWork(tenantId, projectId, workId);
        requirePricedAndPending(work);
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        work.setApprovalToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
        return work;
    }

    /** The office records the customer's answer given in person, by phone or on paper. */
    @Transactional
    public ExtraWork recordDecision(Long tenantId, Long projectId, Long workId, boolean approved, String name) {
        ExtraWork work = requireExtraWork(tenantId, projectId, workId);
        return decide(work, approved, name);
    }

    @Transactional(readOnly = true)
    public ExtraWork byToken(String token) {
        ExtraWork work = extraWorkRepository.findByApprovalToken(token == null ? "" : token)
            .filter(found -> found.getTenant().isActive())
            .orElseThrow(() -> new IllegalArgumentException("Linkki ei ole voimassa"));
        work.getProject().getName();
        work.getTenant().getName();
        return work;
    }

    /** The customer answers on the approval page. */
    @Transactional
    public ExtraWork respond(String token, boolean approved, String name) {
        ExtraWork work = decide(byToken(token), approved, name);
        Long tenantId = work.getTenant().getId();
        push.notify(tenantId, push.office(tenantId), approved ? "Lisätyö hyväksytty" : "Lisätyö hylätty",
            (work.getProject() != null ? work.getProject().getName() + ": " : "") + work.getTitle() + " – " + name.strip(),
            java.util.Map.of("type", "extra-work", "jobId", work.getProject() == null ? "" : String.valueOf(work.getProject().getId())));
        return work;
    }

    private ExtraWork decide(ExtraWork work, boolean approved, String name) {
        requirePricedAndPending(work);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Kirjoita hyväksyjän nimi");
        work.setStatus(approved ? ExtraWorkStatus.APPROVED : ExtraWorkStatus.REJECTED);
        work.setDecisionName(name.trim());
        work.setDecidedAt(LocalDateTime.now());
        return work;
    }

    private static void requirePricedAndPending(ExtraWork work) {
        if (work.getStatus() != ExtraWorkStatus.PENDING) throw new IllegalStateException("Lisätyöhön on jo vastattu");
        if (work.getAmount() == null) throw new IllegalStateException("Hinnoittele lisätyö ennen kuin asiakas hyväksyy sen");
    }

    private static void applyInstalment(ProjectInstalment instalment, String name, BigDecimal amount, LocalDate plannedDate) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Kirjoita maksuerän nimi");
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("Maksuerän summan on oltava yli 0 €");
        instalment.setName(name.trim());
        instalment.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        instalment.setPlannedDate(plannedDate);
    }

    private static void applyExtraWork(ExtraWork work, String title, String description, BigDecimal amount, Integer workSharePercent) {
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Kirjoita lisätyön otsikko");
        if (amount != null && amount.signum() <= 0) throw new IllegalArgumentException("Lisätyön hinnan on oltava yli 0 €");
        int share = workSharePercent == null ? 100 : workSharePercent;
        if (share < 0 || share > 100) throw new IllegalArgumentException("Työn osuuden on oltava 0–100 %");
        work.setTitle(title.trim());
        work.setDescription(description == null || description.isBlank() ? null : description.trim());
        work.setAmount(amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP));
        work.setWorkSharePercent(share);
    }

    private Project requireProject(Long tenantId, Long projectId) {
        return projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
    }

    private ProjectInstalment requireInstalment(Long tenantId, Long projectId, Long instalmentId) {
        return instalmentRepository.findInProject(instalmentId, projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Maksuerää ei löydy"));
    }

    private ExtraWork requireExtraWork(Long tenantId, Long projectId, Long workId) {
        return extraWorkRepository.findInProject(workId, projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Lisätyötä ei löydy"));
    }
}
