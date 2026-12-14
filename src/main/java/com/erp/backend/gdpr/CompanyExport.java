package com.erp.backend.gdpr;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.sql.DataSource;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.services.AuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * GDPR export of a whole company (Asetukset > Tietosuoja): every table with the company's rows, found
 * from the database itself so new tables are included without changes here. Rows of tables without a
 * tenant_id (such as invoice lines) come through their parent. Passwords, key hashes, tokens and
 * encrypted secrets are left out; files are separate entries in the ZIP. Owner only.
 */
@Service
public class CompanyExport {

    /** Columns never exported: login secrets and keys. */
    static final Pattern SECRET = Pattern.compile("(?i).*(password|hash|secret|encrypted|token).*");

    private record Table(String name, String parent, String column) {
    }

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final AuditService audit;
    private final ObjectMapper json;

    public CompanyExport(JdbcTemplate jdbc, DataSource dataSource, AuditService audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.audit = audit;
        this.json = json.copy().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public record Export(String fileName, byte[] zip, int tables, int rows) {
    }

    @Transactional
    public Export export(User user) {
        if (user.getRole() != Role.OWNER || user.isViaApiKey()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Yrityksen tiedot vie yrityksen omistaja.");
        Long tenantId = user.getTenant().getId();
        List<Table> tables = tables();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int rowCount = 0;
        int tableCount = 0;
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            put(zip, "LUEMINUT.txt", readme(user).getBytes(StandardCharsets.UTF_8));
            put(zip, "yritys.json", json.writeValueAsBytes(clean(jdbc.queryForList("select * from tenants where id = ?", tenantId), "tenants", zip)));
            for (Table t : tables) {
                List<Map<String, Object>> rows = t.parent() == null
                    ? jdbc.queryForList("select * from " + t.name() + " where tenant_id = ?", tenantId)
                    : jdbc.queryForList("select c.* from " + t.name() + " c join " + t.parent() + " p on c." + t.column() + " = p.id where p.tenant_id = ?", tenantId);
                if (rows.isEmpty()) continue;
                put(zip, "taulut/" + t.name() + ".json", json.writeValueAsBytes(clean(rows, t.name(), zip)));
                rowCount += rows.size();
                tableCount++;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Export failed", e);
        }
        audit.record("company.export", "Tenant", tenantId, tableCount + " taulua, " + rowCount + " riviä");
        String slug = user.getTenant().getSubdomain() == null ? "yritys" : user.getTenant().getSubdomain();
        return new Export("kentta-" + slug + "-" + java.time.LocalDate.now() + ".zip", out.toByteArray(), tableCount, rowCount);
    }

    /** Drops secret columns, writes binary columns as files and turns dates into text. */
    private List<Map<String, Object>> clean(List<Map<String, Object>> rows, String table, ZipOutputStream zip) throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (var e : row.entrySet()) {
                String column = e.getKey().toLowerCase(Locale.ROOT);
                if (SECRET.matcher(column).matches()) continue;
                Object v = e.getValue();
                if (v instanceof byte[] bytes) {
                    String path = "tiedostot/" + table + "/" + row.getOrDefault("id", row.getOrDefault("ID", out.size())) + "-" + column + ".bin";
                    put(zip, path, bytes);
                    copy.put(column, path);
                } else if (v instanceof Timestamp ts) {
                    copy.put(column, ts.toInstant().toString());
                } else if (v instanceof java.sql.Date d) {
                    copy.put(column, d.toLocalDate().toString());
                } else if (v instanceof java.sql.Time t) {
                    copy.put(column, t.toLocalTime().toString());
                } else if (v instanceof java.sql.Clob clob) {
                    copy.put(column, clob.getSubString(1, (int) clob.length()));
                } else if (v instanceof java.sql.Blob blob) {
                    String path = "tiedostot/" + table + "/" + row.getOrDefault("id", out.size()) + "-" + column + ".bin";
                    put(zip, path, blob.getBytes(1, (int) blob.length()));
                    copy.put(column, path);
                } else {
                    copy.put(column, v);
                }
            }
            out.add(copy);
        }
        return out;
    }

    /** Tables with the company's rows: those with tenant_id, and their children that point to them. */
    private List<Table> tables() {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            String schema = connection.getSchema();
            Set<String> all = new LinkedHashSet<>();
            try (ResultSet rows = meta.getTables(null, schema, "%", new String[] {"TABLE", "BASE TABLE"})) {
                while (rows.next()) {
                    String t = rows.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                    if (!t.equals("tenants") && !t.equals("flyway_schema_history")) all.add(t);
                }
            }
            Set<String> withTenant = new LinkedHashSet<>();
            for (String t : all) {
                try (ResultSet columns = meta.getColumns(null, schema, name(meta, t), null)) {
                    while (columns.next()) if ("tenant_id".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) withTenant.add(t);
                }
            }
            List<Table> out = new ArrayList<>();
            withTenant.forEach((t) -> out.add(new Table(t, null, null)));
            for (String t : all) {
                if (withTenant.contains(t)) continue;
                try (ResultSet keys = meta.getImportedKeys(null, schema, name(meta, t))) {
                    while (keys.next()) {
                        String parent = keys.getString("PKTABLE_NAME").toLowerCase(Locale.ROOT);
                        if (withTenant.contains(parent)) {
                            out.add(new Table(t, parent, keys.getString("FKCOLUMN_NAME").toLowerCase(Locale.ROOT)));
                            break;
                        }
                    }
                }
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String name(DatabaseMetaData meta, String table) throws Exception {
        return meta.storesUpperCaseIdentifiers() ? table.toUpperCase(Locale.ROOT) : table;
    }

    private static void put(ZipOutputStream zip, String path, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static String readme(User user) {
        return "Kenttä: yrityksen tiedot\n\n"
            + "Yritys: " + user.getTenant().getName() + "\n"
            + "Viety: " + Instant.now() + " (UTC), viejä " + user.getEmail() + "\n\n"
            + "yritys.json        yrityksen perustiedot\n"
            + "taulut/*.json      kaikki yrityksen tiedot tauluittain (asiakkaat, työt, tunnit, laskut ...)\n"
            + "tiedostot/         työlle tallennetut tiedostot ja kuvat\n\n"
            + "Salasanat, avainten tiivisteet, kertakäyttölinkit ja salatut tunnukset on jätetty pois.\n";
    }
}
