package com.erp.backend.calendar;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;

/** Calendar feed links and Google / Microsoft calendar connections. */
@RestController
public class CalendarController {

    private final CalendarFeeds feeds;
    private final CalendarConnections connections;
    private final CurrentTenant currentTenant;

    public CalendarController(CalendarFeeds feeds, CalendarConnections connections, CurrentTenant currentTenant) {
        this.feeds = feeds;
        this.connections = connections;
        this.currentTenant = currentTenant;
    }

    public record Overview(CalendarFeeds.FeedInfo feed, List<CalendarConnections.ProviderStatus> providers) {
    }

    public record FeedRequest(String scope) {
    }

    @GetMapping("/api/calendar")
    public Overview overview() {
        User user = currentTenant.requireUser();
        return new Overview(feeds.get(user).orElse(null), connections.status(user));
    }

    @PostMapping("/api/calendar/feed")
    public CalendarFeeds.FeedInfo createFeed(@RequestBody(required = false) FeedRequest request) {
        return feeds.create(currentTenant.requireUser(), request == null ? null : request.scope());
    }

    @DeleteMapping("/api/calendar/feed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeFeed() {
        feeds.revoke(currentTenant.requireUser());
    }

    /** Public: the token in the address is the permission. */
    @GetMapping("/api/calendar/ics/{file}")
    public ResponseEntity<String> ics(@PathVariable String file) {
        String token = file.endsWith(".ics") ? file.substring(0, file.length() - 4) : file;
        return feeds.render(token)
            .map((body) -> ResponseEntity.ok().contentType(MediaType.parseMediaType("text/calendar;charset=UTF-8"))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300").body(body))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/api/calendar/connections/{provider}/start")
    public Map<String, String> start(@PathVariable String provider) {
        return Map.of("url", connections.start(currentTenant.requireUser(), provider, baseUrl()));
    }

    /** Public: Google or Microsoft sends the browser here; the single-use state ties it to the user. */
    @GetMapping("/api/calendar/oauth/{provider}/callback")
    public ResponseEntity<Void> callback(@PathVariable String provider, @RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state, @RequestParam(required = false) String error) {
        String next = connections.callback(provider, code, state, error, baseUrl());
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(next)).build();
    }

    @PostMapping("/api/calendar/connections/{provider}/sync")
    public CalendarConnections.SyncResult sync(@PathVariable String provider) {
        return connections.syncNow(currentTenant.requireUser(), provider);
    }

    @DeleteMapping("/api/calendar/connections/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@PathVariable String provider) {
        connections.disconnect(currentTenant.requireUser(), provider);
    }

    @GetMapping("/api/calendar/busy")
    public List<CalendarConnections.BusyTime> busy(@RequestParam Instant from, @RequestParam Instant to) {
        return connections.busy(currentTenant.requireUser(), from, to);
    }

    private static String baseUrl() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }
}
