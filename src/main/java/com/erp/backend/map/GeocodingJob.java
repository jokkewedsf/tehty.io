package com.erp.backend.map;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.erp.backend.tenancy.TenantScope;

/**
 * Looks up coordinates for job sites and customers whose address is new or changed, newest first and a few at a
 * time and at most one request a second (the public service's rule). Pins a person has moved are
 * never overwritten; addresses that are not found are not tried again until they change.
 */
@Component
public class GeocodingJob {

    private static final Logger log = LoggerFactory.getLogger(GeocodingJob.class);
    private static final int BATCH = 40;

    private final Geocoder geocoder;
    private final JdbcTemplate jdbc;

    public GeocodingJob(Geocoder geocoder, JdbcTemplate jdbc) {
        this.geocoder = geocoder;
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${app.map.geocoding-interval:PT2M}", initialDelayString = "${app.map.geocoding-interval:PT2M}")
    public void run() {
        if (geocoder.enabled()) runOnce(true);
    }

    /** Returns how many addresses were looked up. {@code pause} waits a second between requests. */
    public int runOnce(boolean pause) {
        return TenantScope.asSystem(() -> {
            int done = 0;
            done += batch("projects", "site_address", pause);
            done += batch("customers", "address", pause);
            return done;
        });
    }

    private int batch(String table, String column, boolean pause) {
        List<Map<String, Object>> rows = jdbc.queryForList("select id, " + column + " as address from " + table
            + " where " + column + " is not null and " + column + " <> '' and (geo_source is null or (geo_source <> 'MANUAL' and"
            + " (geocoded_address is null or geocoded_address <> " + column + "))) order by id desc limit " + BATCH);
        int done = 0;
        for (Map<String, Object> row : rows) {
            String address = String.valueOf(row.get("address")).strip();
            Long id = ((Number) row.get("id")).longValue();
            try {
                var point = geocoder.find(address);
                if (point.isPresent()) {
                    jdbc.update("update " + table + " set latitude = ?, longitude = ?, geocoded_address = ?, geo_source = 'AUTO' where id = ?",
                        point.get().latitude(), point.get().longitude(), address, id);
                } else {
                    jdbc.update("update " + table + " set latitude = null, longitude = null, geocoded_address = ?, geo_source = 'FAILED' where id = ?", address, id);
                }
                done++;
            } catch (Exception e) {
                log.warn("Geocoding stopped for now: {}", e.getMessage());
                return done;
            }
            if (pause) {
                try {
                    Thread.sleep(1100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return done;
                }
            }
        }
        return done;
    }
}
