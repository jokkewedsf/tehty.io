package com.erp.backend.map;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;

/** The map under /api/map (office only; a Pro plan feature, see PlanGuard). */
@RestController
public class MapController {

    private final MapService map;
    private final CurrentTenant currentTenant;

    public MapController(MapService map, CurrentTenant currentTenant) {
        this.map = map;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/api/map/config")
    public MapService.Config config() {
        return map.config(currentTenant.requireUser());
    }

    @GetMapping("/api/map/pins")
    public MapService.Pins pins(@RequestParam(required = false) LocalDate day, @RequestParam(required = false) Long technicianId,
                                @RequestParam(required = false) String status, @RequestParam(defaultValue = "false") boolean customers) {
        return map.pins(currentTenant.requireUser(), day, technicianId, status, customers);
    }

    public record Place(double latitude, double longitude) {
    }

    @PutMapping("/api/map/{kind}/{id}/location")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void place(@PathVariable String kind, @PathVariable long id, @RequestBody Place place) {
        map.place(currentTenant.requireUser(), kind.toUpperCase(), id, place.latitude(), place.longitude());
    }

    @GetMapping("/api/map/route")
    public MapService.Route route(@RequestParam long technicianId, @RequestParam LocalDate day) {
        return map.route(currentTenant.requireUser(), technicianId, day);
    }

    @GetMapping("/api/map/nearest")
    public List<MapService.Candidate> nearest(@RequestParam long projectId, @RequestParam LocalDate day) {
        return map.nearest(currentTenant.requireUser(), projectId, day);
    }
}
