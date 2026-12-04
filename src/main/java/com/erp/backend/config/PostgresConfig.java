package com.erp.backend.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import javax.sql.DataSource;

@Configuration
@Profile("prod")
public class PostgresConfig {

    @Bean
    public DataSource dataSource() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(System.getenv().getOrDefault(
            "DB_URL",
            "jdbc:postgresql://localhost:5432/erpdb"
        ));
        config.setUsername(System.getenv().getOrDefault("DB_USERNAME", "erpuser"));
        config.setPassword(System.getenv().getOrDefault("DB_PASSWORD", "erp123"));
        config.setDriverClassName("org.postgresql.Driver");
        config.setMaximumPoolSize(20);
        config.setMinimumIdle(5);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);
        config.setLeakDetectionThreshold(60000);
        config.setAutoCommit(true);

        String sslMode = System.getenv().getOrDefault("DB_SSL_MODE", "require");
        if (!"disable".equalsIgnoreCase(sslMode)) {
            config.addDataSourceProperty("sslmode", sslMode);
            config.addDataSourceProperty("ssl", "true");
        }

        config.setConnectionTestQuery("SELECT 1");
        config.setPoolName("ERPBackendPool");

        return new HikariDataSource(config);
    }
}
