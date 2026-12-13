package com.erp.backend.calendar;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.SecretCipher;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * A personal calendar feed link per user. Anyone with the link can read the calendar, so the token
 * is long and random, can be replaced at any time, and stops working when the user or company does.
 */
@Service
public class CalendarFeeds {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final CalendarFeedRepository feeds;
    private final CalendarEvents events;
    private final SecretCipher cipher;
    private final TenantAddresses addresses;
    private final UserRepository users;
    private final TransactionTemplate transactions;

    public CalendarFeeds(CalendarFeedRepository feeds, CalendarEvents events, SecretCipher cipher, TenantAddresses addresses,
                         UserRepository users, TransactionTemplate transactions) {
        this.transactions = transactions;
        this.feeds = feeds;
        this.events = events;
        this.cipher = cipher;
        this.addresses = addresses;
        this.users = users;
    }

    /** The link and its scope, with ready-made "add to Google / Outlook" links. */
    public record FeedInfo(String url, String webcalUrl, String googleUrl, String outlookUrl, String scope) {
    }

    @Transactional(readOnly = true)
    public Optional<FeedInfo> get(User user) {
        return feeds.findByUserId(user.getId()).map((feed) -> info(user.getTenant(), cipher.decrypt(feed.getTokenSecret(), feed.getTenantId()), feed.getScope()));
    }

    /** Makes a new link (the old one stops working). {@code ALL} shows every visit and is for office users. */
    @Transactional
    public FeedInfo create(User user, String scope) {
        String chosen = scope == null ? "MINE" : scope;
        if (!chosen.equals("MINE") && !chosen.equals("ALL")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon valinta.");
        if (chosen.equals("ALL") && !user.getRole().seesOfficeData()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Koko yrityksen kalenteri on toimiston käyttöön.");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        CalendarRows.Feed feed = feeds.findByUserId(user.getId()).orElseGet(CalendarRows.Feed::new);
        feed.setTenantId(user.getTenant().getId());
        feed.setUserId(user.getId());
        feed.setTokenHash(hash(token));
        feed.setTokenSecret(cipher.encrypt(token, user.getTenant().getId()));
        feed.setScope(chosen);
        feed.setCreatedAt(Instant.now());
        feed.setLastUsedAt(null);
        feeds.save(feed);
        return info(user.getTenant(), token, chosen);
    }

    @Transactional
    public void revoke(User user) {
        feeds.findByUserId(user.getId()).ifPresent(feeds::delete);
    }

    /** The calendar file for a link, or empty when the link is unknown or its user or company is no longer active. */
    public Optional<String> render(String token) {
        return TenantScope.asSystem(() -> transactions.execute((status) -> {
            Optional<CalendarRows.Feed> found = feeds.findByTokenHash(hash(token));
            if (found.isEmpty()) return Optional.<String>empty();
            CalendarRows.Feed feed = found.get();
            User user = users.findById(feed.getUserId()).orElse(null);
            if (user == null || !user.isActive() || !user.getTenant().isActive()) return Optional.<String>empty();
            feed.setLastUsedAt(Instant.now());
            String company = user.getTenant().getName();
            boolean all = feed.getScope().equals("ALL");
            String ics = TenantScope.callAs(TenantScope.tenant(feed.getTenantId()), () -> {
                List<CalendarEvent> list = new ArrayList<>(events.visits(feed.getTenantId(), all ? null : feed.getUserId()));
                list.addAll(events.dueCards(feed.getTenantId(), all ? null : feed.getUserId()));
                return IcsWriter.write(all ? company : company + " – " + user.getFirstName(), list);
            });
            return Optional.of(ics);
        }));
    }

    private FeedInfo info(Tenant tenant, String token, String scope) {
        String url = addresses.linkBase(tenant) + "/api/v1/calendar/ics/" + token + ".ics";
        String webcal = url.replaceFirst("^https?://", "webcal://");
        String encoded = URLEncoder.encode(webcal, StandardCharsets.UTF_8);
        return new FeedInfo(url, webcal, "https://calendar.google.com/calendar/r?cid=" + encoded,
            "https://outlook.live.com/calendar/0/addfromweb?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8)
                + "&name=" + URLEncoder.encode("Kenttä – " + tenant.getName(), StandardCharsets.UTF_8),
            scope);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
