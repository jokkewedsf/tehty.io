package com.erp.backend.jobs;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.UserRepository;

/**
 * Fills a demo company's job hub: contacts, a few diary days, an inspection sign-off, an open
 * customer complaint and a hand-entered cost on its active jobs. Runs inside the demo's import.
 */
@Component
public class DemoJobHub {

    static final String SIGNATURE = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAMgAAAAyCAAAAAA8Oss9AAABKElEQVR42u2YWQ6DMAxE5yS+/y1bqVKXFK9J3CI0+QPk5ZExscHtIgsEIQhBCEIQghCEIAQhCEGqS0QuACLPVTY6FYh8rAmj04C80qnkJVP0nSBjJsm03kY+SQEU6ZdnP/SuE0am99KeYakAtLtx2IOR4aYkPxSknIn/uF3+UB+cj+EyJEgXwDeLOJIInAb6Vd5aTIKKBiS5325Qr9oc1xEJZjQQydZ/ltFxvXVAviQNidVIYsNJU1Q51jqvFqcuyOqBa+5mV2OKrl7W0Hlbi422nlw9P/uGBbTNFtph3Tj2oG9GUhqBxgEO28vciLnN7dBdqCC7R50h5ka3rxQHl1icV388PtkdAKammL8NtHZ30f47qINDkyr/axGEIAQhCEEIQhCC9K07yR4QgOtz7YwAAAAASUVORK5CYII=";

    private final ProjectRepository projects;
    private final UserRepository users;
    private final JobContactRepository contacts;
    private final JobDiaryRepository diary;
    private final JobSignoffRepository signoffs;
    private final JobComplaintRepository complaints;
    private final JobCostRepository costs;
    private final com.erp.backend.forms.Forms forms;
    private final com.erp.backend.repositories.QuoteRepository quotes;
    private final com.erp.backend.services.QuoteCalculationService calculation;

    public DemoJobHub(ProjectRepository projects, UserRepository users, JobContactRepository contacts, JobDiaryRepository diary,
                      JobSignoffRepository signoffs, JobComplaintRepository complaints, JobCostRepository costs,
                      com.erp.backend.forms.Forms forms, com.erp.backend.repositories.QuoteRepository quotes,
                      com.erp.backend.services.QuoteCalculationService calculation) {
        this.forms = forms;
        this.quotes = quotes;
        this.calculation = calculation;
        this.projects = projects;
        this.users = users;
        this.contacts = contacts;
        this.diary = diary;
        this.signoffs = signoffs;
        this.complaints = complaints;
        this.costs = costs;
    }

    public void fill(long tenantId) {
        fillPipeline(tenantId);
        List<Project> active = projects.findByTenantId(tenantId).stream()
            .filter((project) -> project.getStatus() == ProjectStatus.ACTIVE).limit(2).toList();
        List<User> technicians = users.findByTenant(tenantId).stream().filter((user) -> user.getRole() == Role.TECHNICIAN).toList();
        String worker = technicians.isEmpty() ? "Asentaja" : technicians.get(0).getFirstName() + " " + technicians.get(0).getLastName();
        String second = technicians.size() < 2 ? null : technicians.get(1).getFirstName() + " " + technicians.get(1).getLastName();
        LocalDate today = LocalDate.now();
        for (int i = 0; i < active.size(); i++) {
            Project job = active.get(i);
            contact(tenantId, job, 0, i == 0 ? "Ilona Mäkelä" : "Aatu Virtanen", i == 0 ? "Isännöitsijä" : "Asukas", "040 123 4567",
                i == 0 ? "ilona.makela@isannointi.example" : null);
            contact(tenantId, job, 1, "Pekka Huttunen", "Huoltoyhtiö", "050 765 4321", null);
            day(tenantId, job, today.minusDays(1), "Pilvistä, -2 °C", second == null ? worker : worker + ", " + second,
                "Vanhat osat purettu ja uudet asennettu. Työmaa siivottu päivän päätteeksi.", null, worker);
            day(tenantId, job, today.minusDays(2), "Lunta, -6 °C", worker, "Työmaan suojaukset ja purkutyöt.",
                "Seinästä löytyi vanha vesivahinko. Kuvat otettu, isännöitsijälle ilmoitettu.", worker);
        }
        if (active.isEmpty()) return;
        Project first = active.get(0);
        JobRows.Signoff signoff = new JobRows.Signoff();
        signoff.setTenantId(tenantId);
        signoff.setProjectId(first.getId());
        signoff.setKind("INSPECTION");
        signoff.setDescription("Painekoe tehty, ei vuotoja.");
        signoff.setSignerName("Ilona Mäkelä");
        signoff.setSignatureData(SIGNATURE);
        signoff.setSignedAt(Instant.now().minus(1, ChronoUnit.DAYS));
        signoff.setRecordedByName(worker);
        signoffs.save(signoff);
        JobRows.Complaint complaint = new JobRows.Complaint();
        complaint.setTenantId(tenantId);
        complaint.setProjectId(first.getId());
        complaint.setTitle("Lattiakaivon kansi heiluu");
        complaint.setDescription("Asukas huomasi kannen heiluvan suihkun jälkeen.");
        complaint.setSource("CUSTOMER");
        complaint.setReporterName("Aatu Virtanen");
        complaint.setReporterContact("040 555 1234");
        complaints.save(complaint);
        JobRows.Cost cost = new JobRows.Cost();
        cost.setTenantId(tenantId);
        cost.setProjectId(first.getId());
        cost.setCostDate(today.minusDays(3));
        cost.setCostType("EQUIPMENT");
        cost.setDescription("Kuivainvuokra 3 vrk");
        cost.setAmount(new BigDecimal("180.00"));
        costs.save(cost);
        Map<String, Object> pressure = new LinkedHashMap<>();
        pressure.put("system", "Käyttövesi");
        pressure.put("pipe", "Komposiittiputki 16–32 mm");
        pressure.put("medium", "Vesi");
        pressure.put("testPressure", 10.0);
        pressure.put("duration", 30.0);
        pressure.put("pressureStart", 10.0);
        pressure.put("pressureEnd", 9.9);
        pressure.put("leaks", false);
        pressure.put("approved", true);
        pressure.put("notes", "Ei vuotoja. Painehäviö mittaustarkkuuden rajoissa.");
        pressure.put("signature", SIGNATURE);
        forms.createFilled(tenantId, first.getId(), "builtin:painekoe", pressure, worker, true);
        Map<String, Object> handover = new LinkedHashMap<>();
        handover.put("checked", "Kylpyhuoneen vesi- ja viemäriliitokset, lattiakaivo, hanat.");
        handover.put("defects", false);
        forms.createFilled(tenantId, first.getId(), "builtin:luovutus", handover, worker, false);
    }

    /** Owners and follow-up dates on the demo's quotes, and two fresh requests in the pipeline. */
    private void fillPipeline(long tenantId) {
        List<User> office = users.findByTenant(tenantId).stream().filter((user) -> user.getRole() == Role.OWNER || user.getRole() == Role.OFFICE).toList();
        User owner = office.isEmpty() ? null : office.get(0);
        LocalDate today = LocalDate.now();
        int offset = -2;
        for (var quote : quotes.findByTenantId(tenantId)) {
            quote.setOwner(owner);
            if (quote.getStatus() == com.erp.backend.enums.QuoteStatus.SENT || quote.getStatus() == com.erp.backend.enums.QuoteStatus.DRAFT) {
                quote.setFollowUpDate(today.plusDays(offset));
                offset += 3;
            }
            if (quote.getSource() == null) quote.setSource("Puhelin");
        }
        String[][] requests = {
            {"As Oy Koivikko", "Linjasaneerauksen tarjouspyyntö", "Hallitus pyytää tarjousta 24 asunnon linjasaneerauksesta. Kokous ensi kuussa.", "Urakkamaailma"},
            {"Mikko Laaksonen", "Saunan ja pesuhuoneen remontti", "Omakotitalo, noin 8 m². Toive aloittaa maaliskuussa.", "Verkkosivut"},
        };
        for (String[] item : requests) {
            var quote = calculation.createRequest(tenantId,
                new com.erp.backend.services.QuoteCalculationService.QuoteRequest(null, item[0], item[1], null, null, null, null), item[2]);
            quote.setSource(item[3]);
            quote.setOwner(owner);
            quote.setFollowUpDate(today.plusDays(1));
        }
    }

    private void contact(long tenantId, Project job, int position, String name, String role, String phone, String email) {
        JobRows.Contact row = new JobRows.Contact();
        row.setTenantId(tenantId);
        row.setProjectId(job.getId());
        row.setName(name);
        row.setRole(role);
        row.setPhone(phone);
        row.setEmail(email);
        row.setPosition(position);
        contacts.save(row);
    }

    private void day(long tenantId, Project job, LocalDate date, String weather, String workers, String done, String deviations, String author) {
        JobRows.DiaryEntry row = new JobRows.DiaryEntry();
        row.setTenantId(tenantId);
        row.setProjectId(job.getId());
        row.setEntryDate(date);
        row.setWeather(weather);
        row.setWorkers(workers);
        row.setWorkDone(done);
        row.setDeviations(deviations);
        row.setAuthorName(author);
        diary.save(row);
    }
}
