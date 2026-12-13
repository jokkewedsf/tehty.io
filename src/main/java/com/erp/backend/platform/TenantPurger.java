package com.erp.backend.platform;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.tenancy.TenantScope;

/**
 * Permanently removes a company and every row that belongs to it, in one transaction. The order is
 * worked out from the database's foreign keys, so tables added later are covered without changes here:
 * rows that point at others are deleted first; tables without tenant_id are cleared through their parent.
 */
@Component
public class TenantPurger {

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;

    public TenantPurger(JdbcTemplate jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    /** Returns how many rows were deleted from each table. */
    @Transactional
    public Map<String, Integer> purge(long tenantId) {
        return run(tenantId, true);
    }

    /** Deletes the company's data but keeps the company itself (used to reset a demo). */
    @Transactional
    public Map<String, Integer> purgeData(long tenantId) {
        return run(tenantId, false);
    }

    private Map<String, Integer> run(long tenantId, boolean includingCompany) {
        return TenantScope.asSystem(() -> {
            try {
                return deleteAll(tenantId, includingCompany);
            } catch (SQLException e) {
                throw new IllegalStateException("Yrityksen tietojen poisto epäonnistui", e);
            }
        });
    }

    private Map<String, Integer> deleteAll(long tenantId, boolean includingCompany) throws SQLException {
        Schema schema = readSchema();
        Map<String, Integer> deleted = new LinkedHashMap<>();
        for (String table : schema.deletionOrder()) {
            if (schema.hasTenantColumn(table)) {
                for (String selfReference : schema.selfReferences(table)) {
                    jdbc.update("update " + table + " set " + selfReference + " = null where tenant_id = ?", tenantId);
                }
                deleted.put(table, jdbc.update("delete from " + table + " where tenant_id = ?", tenantId));
            } else {
                // A child table without tenant_id: its rows go with their parent's.
                for (ForeignKey key : schema.keysFrom(table)) {
                    if (!schema.hasTenantColumn(key.parent())) continue;
                    deleted.merge(table, jdbc.update("delete from " + table + " where " + key.column()
                        + " in (select id from " + key.parent() + " where tenant_id = ?)", tenantId), Integer::sum);
                }
            }
        }
        if (includingCompany) deleted.put("tenants", jdbc.update("delete from tenants where id = ?", tenantId));
        return deleted;
    }

    private record ForeignKey(String child, String column, String parent) {
    }

    private record Schema(Set<String> tables, Set<String> withTenantColumn, List<ForeignKey> keys) {

        boolean hasTenantColumn(String table) {
            return withTenantColumn.contains(table);
        }

        List<String> selfReferences(String table) {
            return keys.stream().filter(key -> key.child().equals(table) && key.parent().equals(table)).map(ForeignKey::column).toList();
        }

        List<ForeignKey> keysFrom(String table) {
            return keys.stream().filter(key -> key.child().equals(table) && !key.parent().equals(table)).toList();
        }

        /** Tables in an order where no row still points at a row deleted earlier: children first. */
        List<String> deletionOrder() {
            Map<String, Set<String>> children = new HashMap<>();
            for (String table : tables) children.put(table, new HashSet<>());
            for (ForeignKey key : keys) {
                if (!key.child().equals(key.parent()) && children.containsKey(key.parent()) && tables.contains(key.child())) {
                    children.get(key.parent()).add(key.child());
                }
            }
            List<String> order = new ArrayList<>();
            Set<String> remaining = new LinkedHashSet<>(tables);
            while (!remaining.isEmpty()) {
                String next = remaining.stream()
                    .filter(table -> children.get(table).stream().noneMatch(remaining::contains))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Foreign keys form a cycle: " + remaining));
                order.add(next);
                remaining.remove(next);
            }
            return order;
        }
    }

    private Schema readSchema() throws SQLException {
        Set<String> tables = new LinkedHashSet<>();
        Set<String> withTenant = new HashSet<>();
        List<ForeignKey> keys = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            String schema = connection.getSchema();
            try (ResultSet rows = meta.getTables(null, schema, "%", new String[] {"TABLE", "BASE TABLE"})) {
                while (rows.next()) {
                    String table = rows.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                    if (!table.equals("tenants") && !table.equals("flyway_schema_history")) tables.add(table);
                }
            }
            for (String table : tables) {
                try (ResultSet columns = meta.getColumns(null, schema, name(meta, table), null)) {
                    while (columns.next()) {
                        if ("tenant_id".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) withTenant.add(table);
                    }
                }
                try (ResultSet imported = meta.getImportedKeys(null, schema, name(meta, table))) {
                    while (imported.next()) {
                        keys.add(new ForeignKey(table, imported.getString("FKCOLUMN_NAME").toLowerCase(Locale.ROOT),
                            imported.getString("PKTABLE_NAME").toLowerCase(Locale.ROOT)));
                    }
                }
            }
        }
        return new Schema(tables, withTenant, keys);
    }

    /** The table name as this database stores it (H2 upper-cases unquoted names). */
    private static String name(DatabaseMetaData meta, String table) throws SQLException {
        return meta.storesUpperCaseIdentifiers() ? table.toUpperCase(Locale.ROOT) : table;
    }
}
