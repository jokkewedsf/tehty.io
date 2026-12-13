package com.erp.backend.calendar;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.SecretCipher;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * Two-way calendar sync with Google and Microsoft. Each user connects their own calendar:
 * <ul>
 *   <li>out: the user's scheduled visits become events there and follow every change (every
 *       {@code app.calendar.sync-interval}, right after connecting, and on "Synkronoi nyt");</li>
 *   <li>in: busy times from that calendar show on the schedule, as times only, never titles.</li>
 * </ul>
 * Tokens are encrypted per company with SecretCipher. A provider that refuses the tokens marks the
 * connection ERROR, and the user is asked to connect again.
 */
@Service
public class CalendarConnections {

    private static final Logger LOG = LoggerFactory.getLogger(CalendarConnections.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration STATE_LIFETIME = Duration.ofMinutes(10);
    private static final Duration BUSY_CACHE = Duration.ofMinutes(5);
    static final String RECONNECT = "Yhteys kalenteriin on vanhentunut. Yhdistä kalenteri uudelleen.";

    private final Map<CalendarRows.Provider, CalendarProvider> providers = new HashMap<>();
    private final CalendarConnectionRepository connections;
    private final CalendarEventLinkRepository links;
    private final CalendarOAuthStateRepository states;
    private final CalendarEvents events;
    private final SecretCipher cipher;
    private final TenantAddresses addresses;
    private final TenantRepository tenants;
    private final UserRepository users;
    private final AuditService audit;
    private final TransactionTemplate transactions;
    private final String publicUrl;
    private final Map<String, CachedBusy> busyCache = new ConcurrentHashMap<>();

    public CalendarConnections(List<CalendarProvider> providers, CalendarConnectionRepository connections,
                               CalendarEventLinkRepository links, CalendarOAuthStateRepository states, CalendarEvents events,
                               SecretCipher cipher, TenantAddresses addresses, TenantRepository tenants, UserRepository users,
                               AuditService audit, TransactionTemplate transactions,
                               @Value("${app.public-url:}") String publicUrl) {
        providers.forEach((provider) -> this.providers.put(provider.id(), provider));
        this.connections = connections;
        this.links = links;
        this.states = states;
        this.events = events;
        this.cipher = cipher;
        this.addresses = addresses;
        this.tenants = tenants;
        this.users = users;
        this.audit = audit;
        this.transactions = transactions;
        this.publicUrl = publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }

    public record ProviderStatus(String provider, String name, boolean configured, boolean connected, String accountEmail,
                                 String status, Instant lastSyncAt, String lastError) {
    }

    public record SyncResult(int created, int updated, int deleted) {
    }

    public record BusyTime(Long userId, Instant start, Instant end) {
    }

    private record CachedBusy(Instant at, List<CalendarProvider.Busy> busy) {
    }

    public List<ProviderStatus> status(User user) {
        return transactions.execute((tx) -> {
            List<ProviderStatus> result = new ArrayList<>();
            for (CalendarRows.Provider id : CalendarRows.Provider.values()) {
                CalendarProvider provider = providers.get(id);
                Optional<CalendarRows.Connection> connection = connections.findByUserIdAndProvider(user.getId(), id);
                result.add(new ProviderStatus(id.name(), id == CalendarRows.Provider.GOOGLE ? "Google-kalenteri" : "Outlook / Microsoft 365",
                    provider != null && provider.configured(), connection.isPresent(),
                    connection.map(CalendarRows.Connection::getAccountEmail).orElse(null),
                    connection.map(CalendarRows.Connection::getStatus).orElse(null),
                    connection.map(CalendarRows.Connection::getLastSyncAt).orElse(null),
                    connection.map(CalendarRows.Connection::getLastError).orElse(null)));
            }
            return result;
        });
    }

    /** Starts the sign-in: returns the provider's consent page, with a single-use state that expires in ten minutes. */
    public String start(User user, String providerName, String requestBaseUrl) {
        CalendarProvider provider = provider(providerName);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        transactions.executeWithoutResult((tx) -> {
            states.deleteExpired(Instant.now());
            CalendarRows.OAuthState row = new CalendarRows.OAuthState();
            row.setTenantId(user.getTenant().getId());
            row.setUserId(user.getId());
            row.setProvider(provider.id());
            row.setStateHash(CalendarFeeds.hash(state));
            row.setExpiresAt(Instant.now().plus(STATE_LIFETIME));
            states.save(row);
        });
        return provider.authorizationUrl(state, redirectUri(provider, requestBaseUrl));
    }

    /**
     * The provider sends the user back here. Returns where to send the browser next: the company's
     * own address with {@code ?kalenteri=ok|peruttu|virhe}.
     */
    public String callback(String providerName, String code, String state, String error, String requestBaseUrl) {
        CalendarProvider provider = provider(providerName);
        CalendarRows.OAuthState pending = state == null ? null : TenantScope.asSystem(() -> transactions.execute((tx) -> {
            Optional<CalendarRows.OAuthState> found = states.findByStateHash(CalendarFeeds.hash(state));
            found.ifPresent(states::delete); // single use
            return found.filter((row) -> row.getProvider() == provider.id() && row.getExpiresAt().isAfter(Instant.now())).orElse(null);
        }));
        if (pending == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kirjautumislinkki on vanhentunut. Aloita kalenterin yhdistäminen uudelleen.");
        }
        Tenant tenant = TenantScope.asSystem(() -> tenants.findById(pending.getTenantId()).orElseThrow());
        String back = addresses.linkBase(tenant) + "/?kalenteri=";
        if (error != null || code == null) return back + "peruttu";
        try {
            CalendarProvider.Tokens tokens = provider.exchange(code, redirectUri(provider, requestBaseUrl));
            Long connectionId = TenantScope.callAs(TenantScope.tenant(pending.getTenantId()), () -> transactions.execute((tx) -> {
                CalendarRows.Connection connection = connections.findByUserIdAndProvider(pending.getUserId(), provider.id())
                    .orElseGet(CalendarRows.Connection::new);
                connection.setTenantId(pending.getTenantId());
                connection.setUserId(pending.getUserId());
                connection.setProvider(provider.id());
                connection.setAccountEmail(tokens.email());
                connection.setAccessToken(cipher.encrypt(tokens.accessToken(), pending.getTenantId()));
                if (tokens.refreshToken() != null) connection.setRefreshToken(cipher.encrypt(tokens.refreshToken(), pending.getTenantId()));
                connection.setExpiresAt(tokens.expiresAt());
                connection.setStatus("ACTIVE");
                connection.setLastError(null);
                connections.save(connection);
                audit.recordSystem(pending.getTenantId(), "calendar.connected", "CalendarConnection", connection.getId(),
                    provider.id().name() + (tokens.email() == null ? "" : " " + tokens.email()));
                return connection.getId();
            }));
            syncQuietly(pending.getTenantId(), connectionId);
            return back + "ok";
        } catch (CalendarProvider.ProviderException e) {
            LOG.warn("Calendar connect failed for tenant {}: {}", pending.getTenantId(), e.getMessage());
            return back + "virhe";
        }
    }

    public void disconnect(User user, String providerName) {
        CalendarProvider provider = provider(providerName);
        transactions.executeWithoutResult((tx) -> connections.findByUserIdAndProvider(user.getId(), provider.id()).ifPresent((connection) -> {
            // Remove the visits we put in the calendar, then forget the tokens.
            try {
                withToken(connection, provider, (token) -> {
                    for (CalendarRows.EventLink link : links.findByConnectionId(connection.getId())) {
                        if (link.getStartsAt().isAfter(Instant.now())) provider.delete(token, link.getExternalId());
                    }
                    provider.revoke(token);
                    return null;
                });
            } catch (CalendarProvider.ProviderException e) {
                LOG.info("Calendar cleanup on disconnect failed: {}", e.getMessage());
            }
            links.deleteByConnection(connection.getId());
            connections.delete(connection);
            audit.record("calendar.disconnected", "CalendarConnection", connection.getId(), provider.id().name());
        }));
    }

    public SyncResult syncNow(User user, String providerName) {
        CalendarProvider provider = provider(providerName);
        CalendarRows.Connection connection = transactions.execute((tx) -> connections.findByUserIdAndProvider(user.getId(), provider.id())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kalenteria ei ole yhdistetty.")));
        SyncResult result = sync(connection.getTenantId(), connection.getId());
        if (result == null) {
            String message = transactions.execute((tx) -> connections.findById(connection.getId()).map(CalendarRows.Connection::getLastError).orElse(null));
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, message == null ? "Synkronointi epäonnistui." : message);
        }
        return result;
    }

    /** Every active connection, company by company. */
    @Scheduled(fixedDelayString = "${app.calendar.sync-interval:PT10M}", initialDelayString = "${app.calendar.sync-initial-delay:PT2M}")
    public void syncAll() {
        List<CalendarRows.Connection> active = TenantScope.asSystem(() -> transactions.execute((tx) -> connections.findByStatus("ACTIVE")));
        for (CalendarRows.Connection connection : active) {
            CalendarProvider provider = providers.get(connection.getProvider());
            if (provider == null || !provider.configured()) continue;
            syncQuietly(connection.getTenantId(), connection.getId());
        }
    }

    private void syncQuietly(long tenantId, long connectionId) {
        try {
            sync(tenantId, connectionId);
        } catch (RuntimeException e) {
            LOG.warn("Calendar sync failed for connection {}: {}", connectionId, e.getMessage());
        }
    }

    /** Brings the connected calendar in line with the user's visits. Returns null when the provider failed. */
    SyncResult sync(long tenantId, long connectionId) {
        return TenantScope.callAs(TenantScope.tenant(tenantId), () -> transactions.execute((tx) -> {
            CalendarRows.Connection connection = connections.findById(connectionId).orElse(null);
            if (connection == null) return new SyncResult(0, 0, 0);
            CalendarProvider provider = providers.get(connection.getProvider());
            int[] counts = new int[3];
            try {
                Map<Long, CalendarEvent> wanted = new HashMap<>();
                for (CalendarEvent event : events.visits(tenantId, connection.getUserId())) wanted.put(event.projectId(), event);
                Map<Long, CalendarRows.EventLink> existing = new HashMap<>();
                for (CalendarRows.EventLink link : links.findByConnectionId(connectionId)) existing.put(link.getProjectId(), link);

                for (CalendarEvent event : wanted.values()) {
                    CalendarRows.EventLink link = existing.get(event.projectId());
                    String hash = event.contentHash();
                    if (link != null && link.getContentHash().equals(hash)) continue;
                    String externalId;
                    try {
                        externalId = withToken(connection, provider, (token) -> provider.upsert(token, link == null ? null : link.getExternalId(), event));
                    } catch (CalendarProvider.ProviderException e) {
                        // The user deleted the event in their calendar: make it again.
                        if (link == null || (e.status() != 404 && e.status() != 410)) throw e;
                        externalId = withToken(connection, provider, (token) -> provider.upsert(token, null, event));
                    }
                    CalendarRows.EventLink saved = link == null ? new CalendarRows.EventLink() : link;
                    counts[link == null ? 0 : 1]++;
                    saved.setTenantId(tenantId);
                    saved.setConnectionId(connectionId);
                    saved.setProjectId(event.projectId());
                    saved.setExternalId(externalId);
                    saved.setContentHash(hash);
                    saved.setStartsAt(event.start());
                    links.save(saved);
                }
                Instant windowStart = Instant.now().minus(Duration.ofDays(CalendarEvents.DAYS_BACK));
                for (CalendarRows.EventLink link : existing.values()) {
                    if (wanted.containsKey(link.getProjectId())) continue;
                    // Old visits that only left the window stay in the calendar as history.
                    if (link.getStartsAt().isAfter(windowStart)) {
                        withToken(connection, provider, (token) -> { provider.delete(token, link.getExternalId()); return null; });
                        counts[2]++;
                    }
                    links.delete(link);
                }
                connection.setLastSyncAt(Instant.now());
                connection.setLastError(null);
                connection.setStatus("ACTIVE");
                return new SyncResult(counts[0], counts[1], counts[2]);
            } catch (CalendarProvider.ProviderException e) {
                connection.setLastError(e.reconnect() ? RECONNECT : e.getMessage());
                if (e.reconnect()) connection.setStatus("ERROR");
                return null;
            }
        }));
    }

    /**
     * Busy times from connected calendars between {@code from} and {@code to}: everyone's for office
     * users, only one's own for technicians. A calendar that fails is left out.
     */
    public List<BusyTime> busy(User user, Instant from, Instant to) {
        if (Duration.between(from, to).toDays() > 62 || !to.isAfter(from)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse enintään kahden kuukauden jakso.");
        }
        List<CalendarRows.Connection> active = transactions.execute((tx) -> connections.findByTenantId(user.getTenant().getId()).stream()
            .filter((connection) -> connection.getStatus().equals("ACTIVE"))
            .filter((connection) -> user.getRole().seesOfficeData() || connection.getUserId().equals(user.getId()))
            .toList());
        List<BusyTime> result = new ArrayList<>();
        for (CalendarRows.Connection connection : active) {
            CalendarProvider provider = providers.get(connection.getProvider());
            if (provider == null || !provider.configured()) continue;
            String key = connection.getId() + "|" + from + "|" + to;
            CachedBusy cached = busyCache.get(key);
            List<CalendarProvider.Busy> busy;
            if (cached != null && cached.at().plus(BUSY_CACHE).isAfter(Instant.now())) {
                busy = cached.busy();
            } else {
                try {
                    busy = transactions.execute((tx) -> {
                        CalendarRows.Connection fresh = connections.findById(connection.getId()).orElseThrow();
                        Set<String> own = new HashSet<>();
                        links.findByConnectionId(fresh.getId()).forEach((link) -> own.add(link.getExternalId()));
                        return withToken(fresh, provider, (token) -> provider.busy(token, from, to, own));
                    });
                    busyCache.put(key, new CachedBusy(Instant.now(), busy));
                } catch (CalendarProvider.ProviderException e) {
                    LOG.info("Busy times unavailable for connection {}: {}", connection.getId(), e.getMessage());
                    continue;
                }
            }
            for (CalendarProvider.Busy slot : busy) result.add(new BusyTime(connection.getUserId(), slot.start(), slot.end()));
        }
        if (busyCache.size() > 5000) busyCache.clear();
        return result;
    }

    /** Calls the provider with a fresh access token; on 401 refreshes once and retries. Must run in a transaction. */
    private <T> T withToken(CalendarRows.Connection connection, CalendarProvider provider, Function<String, T> call) {
        String token = connection.getExpiresAt() != null && connection.getExpiresAt().isBefore(Instant.now().plusSeconds(60))
            ? refresh(connection, provider)
            : cipher.decrypt(connection.getAccessToken(), connection.getTenantId());
        try {
            return call.apply(token);
        } catch (CalendarProvider.ProviderException e) {
            if (e.status() != 401) throw e;
            return call.apply(refresh(connection, provider));
        }
    }

    private String refresh(CalendarRows.Connection connection, CalendarProvider provider) {
        if (connection.getRefreshToken() == null) throw new CalendarProvider.ProviderException(RECONNECT, 401, true);
        CalendarProvider.Tokens tokens;
        try {
            tokens = provider.refresh(cipher.decrypt(connection.getRefreshToken(), connection.getTenantId()));
        } catch (CalendarProvider.ProviderException e) {
            if (e.status() == 400 || e.status() == 401) throw new CalendarProvider.ProviderException(RECONNECT, e.status(), true);
            throw e;
        }
        connection.setAccessToken(cipher.encrypt(tokens.accessToken(), connection.getTenantId()));
        if (tokens.refreshToken() != null) connection.setRefreshToken(cipher.encrypt(tokens.refreshToken(), connection.getTenantId()));
        connection.setExpiresAt(tokens.expiresAt());
        connections.save(connection);
        return tokens.accessToken();
    }

    private CalendarProvider provider(String name) {
        CalendarRows.Provider id;
        try {
            id = CalendarRows.Provider.valueOf(name.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Tuntematon kalenteripalvelu.");
        }
        CalendarProvider provider = providers.get(id);
        if (provider == null || !provider.configured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Tätä kalenteria ei ole vielä otettu käyttöön palvelussa.");
        }
        return provider;
    }

    /** One fixed address per provider, as registered with Google and Microsoft: the service's main address. */
    private String redirectUri(CalendarProvider provider, String requestBaseUrl) {
        String base = publicUrl.isBlank() ? requestBaseUrl : publicUrl;
        return base + "/api/v1/calendar/oauth/" + provider.id().name().toLowerCase(java.util.Locale.ROOT) + "/callback";
    }
}
