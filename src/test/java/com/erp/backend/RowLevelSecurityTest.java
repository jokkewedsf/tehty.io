package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.tenancy.TenantScope;

/**
 * PostgreSQL itself keeps companies apart (row-level security), even for raw SQL that skips the
 * application's own filters. Runs only on PostgreSQL: mvn test -Dspring.profiles.active=pgtest
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "spring.profiles.active", matches = ".*pgtest.*")
class RowLevelSecurityTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private TenantRepository tenants;

    private long companyA;
    private long companyB;

    @BeforeEach
    void twoCompaniesWithACustomerEach() {
        companyA = company("rls-a");
        companyB = company("rls-b");
        for (long company : List.of(companyA, companyB)) {
            jdbc.update("insert into customers (tenant_id, name, type, status, created_at, updated_at) values (?, ?, 'COMPANY', 'ACTIVE', now(), now())",
                company, "Asiakas " + company);
        }
    }

    @AfterEach
    void clearScope() {
        TenantScope.clear();
    }

    @Test
    void everyTableIsProtected() {
        List<String> unprotected = jdbc.queryForList("""
            select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = current_schema() and c.relkind = 'r'
               and c.relname <> 'flyway_schema_history'
               and not (c.relrowsecurity and c.relforcerowsecurity)
            """, String.class);
        assertThat(unprotected).as("tables without forced row-level security").isEmpty();
    }

    @Test
    void aCompanySeesOnlyItsOwnRowsEvenWithRawSql() {
        TenantScope.set(TenantScope.tenant(companyA));
        List<Long> visible = inTransaction(() -> jdbc.queryForList(
            "select distinct tenant_id from customers where tenant_id in (?, ?)", Long.class, companyA, companyB));
        assertThat(visible).containsExactly(companyA);
        Integer tenantRows = inTransaction(() -> jdbc.queryForObject("select count(*) from tenants", Integer.class));
        assertThat(tenantRows).isEqualTo(1);
    }

    @Test
    void aCompanyReadsButCannotChangePlatformSwitches() {
        TenantScope.set(TenantScope.tenant(companyA));
        assertThat(inTransaction(() -> jdbc.queryForObject("select count(*) from platform_feature_flags", Integer.class))).isNotNull();
        assertThatThrownBy(() -> inTransaction(() -> jdbc.update(
                "insert into platform_feature_flags (flag_key, enabled, updated_at) values ('RLS_TEST', true, now())")))
            .rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void aCompanyCannotWriteRowsForAnotherCompany() {
        TenantScope.set(TenantScope.tenant(companyA));
        assertThatThrownBy(() -> inTransaction(() -> jdbc.update(
                "insert into customers (tenant_id, name, type, status, created_at, updated_at) values (?, 'Väärä', 'COMPANY', 'ACTIVE', now(), now())", companyB)))
            .rootCause().hasMessageContaining("row-level security");
        Integer changed = inTransaction(() -> jdbc.update("update customers set name = 'Muutettu' where tenant_id = ?", companyB));
        assertThat(changed).isZero();
    }

    @Test
    void withoutACompanyNothingIsVisible() {
        TenantScope.set(TenantScope.NONE);
        Integer rows = inTransaction(() -> jdbc.queryForObject("select count(*) from customers", Integer.class));
        assertThat(rows).isZero();
    }

    @Test
    void systemScopeSeesEveryCompany() {
        TenantScope.set(TenantScope.SYSTEM);
        List<Long> visible = inTransaction(() -> jdbc.queryForList(
            "select distinct tenant_id from customers where tenant_id in (?, ?) order by 1", Long.class, companyA, companyB));
        assertThat(visible).containsExactly(companyA, companyB);
    }

    @Test
    void lookingAcrossCompaniesInsideATransactionSwitchesBackAfterwards() {
        TenantScope.set(TenantScope.tenant(companyA));
        List<Integer> counts = inTransaction(() -> {
            String sql = "select count(distinct tenant_id) from customers where tenant_id in (" + companyA + ", " + companyB + ")";
            int before = jdbc.queryForObject(sql, Integer.class);
            int across = TenantScope.asSystem(() -> jdbc.queryForObject(sql, Integer.class));
            int after = jdbc.queryForObject(sql, Integer.class);
            return List.of(before, across, after);
        });
        assertThat(counts).containsExactly(1, 2, 1);
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    private long company(String subdomain) {
        return tenants.findBySubdomain(subdomain).orElseGet(() -> {
            Tenant tenant = new Tenant();
            tenant.setName("RLS " + subdomain);
            tenant.setSubdomain(subdomain);
            return tenants.save(tenant);
        }).getId();
    }
}
