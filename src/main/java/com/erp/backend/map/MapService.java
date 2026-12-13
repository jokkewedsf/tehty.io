package com.erp.backend.map;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.UserRepository;

/**
 * The map: job sites and customers as pins, a technician's day as a route with estimated drive
 * times, the nearest technicians for a job, and moving a pin by hand. Distances are straight lines
 * times a road factor at an average speed, so times are estimates (a routing service can replace
 * {@link #driveMinutes} later). For the office only.
 */
@Service
public class MapService {

    static final double ROAD_FACTOR = 1.3;
    static final double AVERAGE_KMH = 55;

    public record Config(String tileUrl, String attribution, boolean geocoding) {
    }

    public record Pin(String kind, Long id, String code, String title, String subtitle, String address, double latitude, double longitude,
                      String status, String visitStatus, Long technicianId, String technicianName, LocalDateTime scheduledStart, boolean manual) {
    }

    public record Missing(Long id, String kind, String title, String address, String reason) {
    }

    public record Pins(List<Pin> pins, List<Missing> missing) {
    }

    public record Stop(int order, Long projectId, String code, String title, String address, Double latitude, Double longitude,
                       LocalDateTime scheduledStart, LocalDateTime scheduledEnd, Double kmFromPrevious, Integer minutesFromPrevious) {
    }

    public record Route(Long technicianId, String technicianName, LocalDate date, List<Stop> stops, double totalKm, int totalDriveMinutes,
                        List<Long> suggestedOrder, Double suggestedKm) {
    }

    public record Candidate(Long technicianId, String name, int visitsThatDay, double scheduledHours, Double kmToNearestVisit, String nearestVisit) {
    }

    private final ProjectRepository projects;
    private final CustomerRepository customers;
    private final UserRepository users;
    private final String tileUrl;
    private final String attribution;
    private final Geocoder geocoder;

    public MapService(ProjectRepository projects, CustomerRepository customers, UserRepository users, Geocoder geocoder,
                      @Value("${app.map.tile-url:https://tile.openstreetmap.org/{z}/{x}/{y}.png}") String tileUrl,
                      @Value("${app.map.attribution:© OpenStreetMap -tekijät}") String attribution) {
        this.projects = projects;
        this.customers = customers;
        this.users = users;
        this.geocoder = geocoder;
        this.tileUrl = tileUrl;
        this.attribution = attribution;
    }

    public Config config(User user) {
        requireOffice(user);
        return new Config(tileUrl, attribution, geocoder.enabled());
    }

    /** Open jobs (and customers, if asked) on the map; jobs and customers without a location are listed apart. */
    @Transactional(readOnly = true)
    public Pins pins(User user, LocalDate day, Long technicianId, String status, boolean withCustomers) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        List<Pin> pins = new ArrayList<>();
        List<Missing> missing = new ArrayList<>();
        java.util.Map<Long, String> names = new java.util.HashMap<>();
        users.findByTenant(tenantId).forEach((u) -> names.put(u.getId(), (u.getFirstName() + " " + u.getLastName()).strip()));
        for (Project p : projects.findByTenantId(tenantId)) {
            if (p.getStatus() == ProjectStatus.CANCELLED || p.getStatus() == ProjectStatus.COMPLETED) continue;
            if (status != null && !status.isBlank() && (p.getStatus() == null || !p.getStatus().name().equals(status))) continue;
            if (technicianId != null && !technicianId.equals(p.getTechnicianId())) continue;
            if (day != null && (p.getScheduledStart() == null || !p.getScheduledStart().toLocalDate().equals(day))) continue;
            if (p.getLatitude() == null || p.getLongitude() == null) {
                missing.add(new Missing(p.getId(), "JOB", p.getCode() + " " + p.getName(), p.getSiteAddress(), reason(p.getSiteAddress(), p.getGeoSource())));
                continue;
            }
            pins.add(new Pin("JOB", p.getId(), p.getCode(), p.getName(), p.getCustomer() != null ? p.getCustomer().getName() : p.getClientName(),
                p.getSiteAddress(), p.getLatitude(), p.getLongitude(), p.getStatus() == null ? null : p.getStatus().name(), p.getVisitStatus(),
                p.getTechnicianId(), p.getTechnicianId() == null ? null : names.get(p.getTechnicianId()), p.getScheduledStart(), "MANUAL".equals(p.getGeoSource())));
        }
        if (withCustomers) {
            for (Customer c : customers.findByTenantId(tenantId)) {
                if (c.getLatitude() == null || c.getLongitude() == null) {
                    if (c.getAddress() != null && !c.getAddress().isBlank()) missing.add(new Missing(c.getId(), "CUSTOMER", c.getName(), c.getAddress(), reason(c.getAddress(), c.getGeoSource())));
                    continue;
                }
                pins.add(new Pin("CUSTOMER", c.getId(), null, c.getName(), c.getType() == null ? null : c.getType().name(), c.getAddress(),
                    c.getLatitude(), c.getLongitude(), null, null, null, null, null, "MANUAL".equals(c.getGeoSource())));
            }
        }
        return new Pins(pins, missing);
    }

    private String reason(String address, String source) {
        if (address == null || address.isBlank()) return "Osoite puuttuu";
        if ("FAILED".equals(source)) return "Osoitetta ei löytynyt kartalta";
        return geocoder.enabled() ? "Sijaintia haetaan" : "Sijaintihaku ei ole käytössä";
    }

    /** Puts a pin where a person dropped it; it is not looked up again until the address changes by hand to something new. */
    @Transactional
    public void place(User user, String kind, long id, double latitude, double longitude) {
        requireOffice(user);
        if (latitude < 59 || latitude > 70.2 || longitude < 19 || longitude > 31.7) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sijainti on Suomen ulkopuolella.");
        }
        Long tenantId = user.getTenant().getId();
        if ("JOB".equals(kind)) {
            Project p = projects.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
            p.setLatitude(latitude);
            p.setLongitude(longitude);
            p.setGeoSource("MANUAL");
            p.setGeocodedAddress(p.getSiteAddress());
            projects.save(p);
        } else if ("CUSTOMER".equals(kind)) {
            Customer c = customers.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy."));
            c.setLatitude(latitude);
            c.setLongitude(longitude);
            c.setGeoSource("MANUAL");
            c.setGeocodedAddress(c.getAddress());
            customers.save(c);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon kohde.");
        }
    }

    /** A technician's visits on a day in time order, with legs between them, and a shorter order if there is one. */
    @Transactional(readOnly = true)
    public Route route(User user, long technicianId, LocalDate day) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        User technician = users.findByTenant(tenantId).stream().filter((u) -> u.getId().equals(technicianId)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asentajaa ei löydy."));
        List<Project> visits = visits(tenantId, technicianId, day);
        List<Stop> stops = new ArrayList<>();
        double total = 0;
        int minutes = 0;
        Project previous = null;
        for (Project p : visits) {
            Double km = null;
            Integer drive = null;
            if (previous != null && located(previous) && located(p)) {
                km = round(roadKm(previous, p));
                drive = driveMinutes(km);
                total += km;
                minutes += drive;
            }
            stops.add(new Stop(stops.size() + 1, p.getId(), p.getCode(), p.getName(), p.getSiteAddress(), p.getLatitude(), p.getLongitude(),
                p.getScheduledStart(), p.getScheduledEnd(), km, drive));
            previous = p;
        }
        List<Project> located = visits.stream().filter(MapService::located).toList();
        List<Project> better = nearestNeighbour(located);
        double betterKm = length(better);
        boolean shorter = located.size() >= 3 && betterKm < length(located) - 1;
        return new Route(technicianId, (technician.getFirstName() + " " + technician.getLastName()).strip(), day, stops, round(total), minutes,
            shorter ? better.stream().map(Project::getId).toList() : List.of(), shorter ? round(betterKm) : null);
    }

    /** Technicians for a job on a day: those with a visit closest to the site first, then the ones with the most free time. */
    @Transactional(readOnly = true)
    public List<Candidate> nearest(User user, long projectId, LocalDate day) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        Project job = projects.findByIdAndTenantId(projectId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
        List<Candidate> candidates = new ArrayList<>();
        for (User u : users.findByTenant(tenantId)) {
            if (!u.isActive() || u.getRole() != Role.TECHNICIAN) continue;
            List<Project> visits = visits(tenantId, u.getId(), day);
            double hours = visits.stream().filter((v) -> v.getScheduledEnd() != null)
                .mapToDouble((v) -> java.time.Duration.between(v.getScheduledStart(), v.getScheduledEnd()).toMinutes() / 60.0).sum();
            Double best = null;
            String bestName = null;
            if (located(job)) {
                for (Project v : visits) {
                    if (!located(v) || v.getId().equals(job.getId())) continue;
                    double km = roadKm(v, job);
                    if (best == null || km < best) { best = km; bestName = v.getCode() + " " + v.getName(); }
                }
            }
            candidates.add(new Candidate(u.getId(), (u.getFirstName() + " " + u.getLastName()).strip(), visits.size(), round(hours),
                best == null ? null : round(best), bestName));
        }
        candidates.sort(Comparator.comparing((Candidate c) -> c.kmToNearestVisit() == null ? Double.MAX_VALUE : c.kmToNearestVisit())
            .thenComparingDouble(Candidate::scheduledHours));
        return candidates;
    }

    private List<Project> visits(Long tenantId, Long technicianId, LocalDate day) {
        return projects.findByTenantId(tenantId).stream()
            .filter((p) -> technicianId.equals(p.getTechnicianId()) && p.getScheduledStart() != null && p.getScheduledStart().toLocalDate().equals(day))
            .filter((p) -> p.getStatus() != ProjectStatus.CANCELLED)
            .sorted(Comparator.comparing(Project::getScheduledStart)).toList();
    }

    static List<Project> nearestNeighbour(List<Project> stops) {
        if (stops.size() < 3) return stops;
        List<Project> left = new ArrayList<>(stops.subList(1, stops.size()));
        List<Project> order = new ArrayList<>(List.of(stops.get(0)));
        while (!left.isEmpty()) {
            Project last = order.get(order.size() - 1);
            Project next = left.stream().min(Comparator.comparingDouble((p) -> roadKm(last, p))).orElseThrow();
            order.add(next);
            left.remove(next);
        }
        return order;
    }

    static double length(List<Project> stops) {
        double total = 0;
        for (int i = 1; i < stops.size(); i++) total += roadKm(stops.get(i - 1), stops.get(i));
        return total;
    }

    static double roadKm(Project a, Project b) {
        return haversineKm(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude()) * ROAD_FACTOR;
    }

    static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    static int driveMinutes(double km) {
        return (int) Math.round(km / AVERAGE_KMH * 60 + (km > 0.5 ? 5 : 0));
    }

    private static boolean located(Project p) {
        return p.getLatitude() != null && p.getLongitude() != null;
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static void requireOffice(User user) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Kartta on toimiston näkymä.");
        Objects.requireNonNull(user.getTenant());
    }
}
