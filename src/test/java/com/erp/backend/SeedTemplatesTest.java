package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.seed.SeedImporter;
import com.erp.backend.seed.SeedTemplates;
import com.erp.backend.seed.SeedValidator;
import com.erp.backend.seed.TenantSeed;
import com.erp.backend.tenancy.TenantScope;

/** The industry templates are valid tenant-seed.v1 and import completely; bad seeds are refused whole. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
class SeedTemplatesTest {

    @Autowired private SeedTemplates templates;
    @Autowired private SeedImporter importer;
    @Autowired private ProvisioningService provisioning;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void everyIndustryTemplateIsValidAndImports() {
        for (String industry : templates.industries()) {
            TenantSeed seed = templates.template(industry);
            assertThat(SeedValidator.problems(seed)).as(industry).isEmpty();
            long tenantId = newCompany(industry);
            SeedImporter.Summary summary = importer.importInto(tenantId, seed);
            assertThat(summary.jobs()).as(industry).isEqualTo(seed.jobs().size());
            assertThat(summary.invoices()).as(industry).isGreaterThanOrEqualTo(3);
            assertThat(count("projects", tenantId)).isEqualTo(seed.jobs().size());
            assertThat(count("timesheet_entries", tenantId)).isEqualTo(summary.hours());
            assertThat(count("quotes", tenantId)).isEqualTo(seed.quotes().size());
            assertThat(count("work_types", tenantId)).isEqualTo(seed.workTypes().size());
            assertThat(count("invoices", tenantId)).as(industry + " invoices").isEqualTo(summary.invoices());
            // Today's work is on the schedule, with a technician.
            Long visitsToday = TenantScope.asSystem(() -> jdbc.queryForObject(
                "select count(*) from projects where tenant_id = ? and technician_id is not null and cast(scheduled_start as date) = current_date",
                Long.class, tenantId));
            assertThat(visitsToday).as(industry + " visits today").isGreaterThanOrEqualTo(2);
        }
    }

    @Test
    void aSeedWithProblemsIsRefusedWithEveryProblemListed() {
        TenantSeed seed = templates.template("LVI");
        TenantSeed.Job job = seed.jobs().get(0);
        TenantSeed.Job broken = new TenantSeed.Job(job.key(), "ei-ole", job.name(), job.siteAddress(), job.description(), "VALMIS",
            job.startDay(), job.endDay(), 140, job.budget(), job.billingMode(), job.workSharePercent(), job.visit(), job.checklist(),
            job.photos(), job.budgetLines(), List.of(new TenantSeed.Hours("kuka", "XX", 0, "16:00", "08:00", 0, "x", false)),
            job.materials(), job.instalments(), job.extraWorks(), job.invoice(), job.fieldNotes());
        TenantSeed bad = new TenantSeed(seed.schema(), seed.company(), seed.workTypes(), seed.materials(), seed.people(),
            seed.customers(), List.of(broken), seed.quotes(), seed.tasks());

        assertThat(SeedValidator.problems(bad)).contains(
            "jobs[0].customer: tuntematon asiakas \"ei-ole\"",
            "jobs[0].progress: oltava 0–100",
            "jobs[0].hours[0].person: tuntematon henkilö \"kuka\"",
            "jobs[0].hours[0].workType: tuntematon työlaji \"XX\"",
            "jobs[0].hours[0]: loppu ennen alkua");
        long tenantId = newCompany("BAD");
        assertThatThrownBy(() -> importer.importInto(tenantId, bad)).hasMessageStartingWith("Aineisto ei kelpaa");
        assertThat(count("customers", tenantId)).isZero();
    }

    private long newCompany(String label) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        return provisioning.provision(new ProvisioningService.Request("seed-" + unique, "Malli " + label + " " + unique + " Oy",
            "0112038-9", null, "Omi", "Staja", "seed-" + unique + "@example.fi", "salasana-123")).tenantId();
    }

    private long count(String table, long tenantId) {
        return TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from " + table + " where tenant_id = ?", Long.class, tenantId));
    }
}
