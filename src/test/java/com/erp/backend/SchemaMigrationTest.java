package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Builds the database only from the Flyway migrations, then lets Hibernate validate the
 * entities against it. Fails when an entity changes without a matching migration.
 * Runs on H2 in PostgreSQL mode; the same migrations were also checked on PostgreSQL 16.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:migrationcheck;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate"
})
class SchemaMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationsMatchTheEntities() {
        Integer applied = jdbc.queryForObject(
            "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"success\" = TRUE", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(1);
    }
}
