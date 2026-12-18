package com.erp.backend.jobs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Project;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The job card's details from Jobi's project form: contract value, project number, delivery date,
 * references for sales and purchase invoices, allowed work types, tracking codes, project manager and
 * foreman, on-site contact and the job's own purchase margin. In requests, null leaves a field as it
 * is and an empty text (or list) clears it.
 */
@Service
public class ProjectDetails {

    public record Code(String name, String value) {
    }

    public record Details(BigDecimal contractValue, String projectNumber, LocalDate deliveryDate, String buyerReference, String purchaseReference,
                          List<Long> allowedWorkTypes, List<Code> trackingCodes, Long projectManagerId, Long foremanId,
                          String contactPhone, String contactEmail, BigDecimal purchaseMarginPercent, String marginMethod) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final UserRepository users;
    private final WorkTypeRepository workTypes;
    private final ProjectRepository projects;

    public ProjectDetails(UserRepository users, WorkTypeRepository workTypes, ProjectRepository projects) {
        this.users = users;
        this.workTypes = workTypes;
        this.projects = projects;
    }

    public static Details of(Project p) {
        return new Details(p.getContractValue(), p.getProjectNumber(), p.getDeliveryDate(), p.getBuyerReference(), p.getPurchaseReference(),
            allowed(p), codes(p), p.getProjectManager() == null ? null : p.getProjectManager().getId(), p.getForemanId(),
            p.getContactPhone(), p.getContactEmail(), p.getPurchaseMarginPercent(), p.getMarginMethod());
    }

    /** The work type ids the job allows; empty means every work type. */
    public static List<Long> allowed(Project p) {
        if (p.getAllowedWorkTypes() == null || p.getAllowedWorkTypes().isBlank()) return List.of();
        return Arrays.stream(p.getAllowedWorkTypes().split(",")).map(String::strip).filter((s) -> !s.isEmpty()).map(Long::valueOf).toList();
    }

    public static List<Code> codes(Project p) {
        if (p.getTrackingCodes() == null || p.getTrackingCodes().isBlank()) return List.of();
        try {
            return JSON.readValue(p.getTrackingCodes(), new TypeReference<List<Code>>() { });
        } catch (Exception e) {
            return List.of();
        }
    }

    public void apply(Long tenantId, Project p, Details d) {
        if (d == null) return;
        if (d.contractValue() != null) {
            if (d.contractValue().signum() < 0) p.setContractValue(null);
            else if (d.contractValue().compareTo(new BigDecimal("100000000")) > 0) throw bad("Tarkista työn arvo.");
            else p.setContractValue(d.contractValue().setScale(2, RoundingMode.HALF_UP));
        }
        if (d.projectNumber() != null) p.setProjectNumber(text(d.projectNumber(), 60));
        if (d.deliveryDate() != null) p.setDeliveryDate(d.deliveryDate().getYear() < 2000 ? null : d.deliveryDate());
        if (d.buyerReference() != null) p.setBuyerReference(text(d.buyerReference(), 70));
        if (d.purchaseReference() != null) {
            String ref = text(d.purchaseReference(), 70);
            if (ref != null) {
                // One job per reference, so an incoming purchase invoice finds exactly one job.
                Optional<Project> other = projects.findByTenantId(tenantId).stream()
                    .filter((j) -> !Objects.equals(j.getId(), p.getId()) && ref.equalsIgnoreCase(j.getPurchaseReference())).findFirst();
                if (other.isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ostolaskuviite " + ref + " on jo työllä " + other.get().getCode() + ".");
            }
            p.setPurchaseReference(ref);
        }
        if (d.allowedWorkTypes() != null) {
            List<Long> ids = d.allowedWorkTypes().stream().filter(Objects::nonNull).distinct().toList();
            for (Long id : ids) if (workTypes.findByIdAndTenantId(id, tenantId).isEmpty()) throw bad("Työlajia ei löydy.");
            p.setAllowedWorkTypes(ids.isEmpty() ? null : String.join(",", ids.stream().map(String::valueOf).toList()));
        }
        if (d.trackingCodes() != null) {
            List<Code> clean = new ArrayList<>();
            for (Code c : d.trackingCodes()) {
                String name = c == null ? null : text(c.name(), 40);
                String value = c == null ? null : text(c.value(), 60);
                if (name == null && value == null) continue;
                if (name == null || value == null) throw bad("Anna seurantakoodille nimi ja arvo.");
                clean.add(new Code(name, value));
            }
            if (clean.size() > 10) throw bad("Seurantakoodeja voi olla enintään 10.");
            try {
                p.setTrackingCodes(clean.isEmpty() ? null : JSON.writeValueAsString(clean));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        if (d.projectManagerId() != null) {
            p.setProjectManager(d.projectManagerId() <= 0 ? null
                : users.findByIdAndTenantId(d.projectManagerId(), tenantId).orElseThrow(() -> bad("Projektipäällikköä ei löydy.")));
        }
        if (d.foremanId() != null) {
            if (d.foremanId() <= 0) p.setForemanId(null);
            else p.setForemanId(users.findByIdAndTenantId(d.foremanId(), tenantId).orElseThrow(() -> bad("Työnjohtajaa ei löydy.")).getId());
        }
        if (d.contactPhone() != null) {
            String phone = text(d.contactPhone(), 40);
            if (phone != null && !phone.matches("[+0-9 ()-]{5,40}")) throw bad("Puhelinnumero ei kelpaa.");
            p.setContactPhone(phone);
        }
        if (d.contactEmail() != null) {
            String email = text(d.contactEmail(), 200);
            if (email != null && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw bad("Sähköposti ei kelpaa.");
            p.setContactEmail(email);
        }
        if (d.purchaseMarginPercent() != null) {
            BigDecimal m = d.purchaseMarginPercent();
            if (m.signum() < 0) p.setPurchaseMarginPercent(null);
            else if (m.compareTo(BigDecimal.valueOf(500)) > 0) throw bad("Katteen on oltava 0–500 %.");
            else p.setPurchaseMarginPercent(m.setScale(2, RoundingMode.HALF_UP));
        }
        if (d.marginMethod() != null) {
            String m = text(d.marginMethod(), 10);
            if (m != null && !m.equals("MARKUP") && !m.equals("MARGIN")) throw bad("Katteen laskentatapa ei kelpaa.");
            p.setMarginMethod(m);
        }
    }

    /** A margin counted from the sales price as the markup on cost that gives it: 20 % → 25 %. */
    public static BigDecimal asMarkup(BigDecimal percent, String method) {
        if (percent == null || !"MARGIN".equals(method)) return percent;
        if (percent.compareTo(BigDecimal.valueOf(95)) >= 0) return BigDecimal.valueOf(500);
        return percent.multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(100).subtract(percent), 2, RoundingMode.HALF_UP).min(BigDecimal.valueOf(500));
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
