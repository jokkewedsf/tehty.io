package com.erp.backend.services;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down password guessing: after 5 failed logins for one email address,
 * further attempts are refused for 15 minutes. Kept in memory, per server instance.
 */
@Service
public class LoginAttemptService {

    static final int MAX_FAILURES = 5;
    static final Duration LOCK_TIME = Duration.ofMinutes(15);

    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptService() {
        this(Clock.systemUTC());
    }

    LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    public boolean isLocked(String email) {
        Attempts entry = attempts.get(key(email));
        return entry != null && entry.lockedUntil != null && clock.instant().isBefore(entry.lockedUntil);
    }

    public void failed(String email) {
        Instant now = clock.instant();
        attempts.compute(key(email), (k, entry) -> {
            Attempts next = entry == null || (entry.lockedUntil != null && !now.isBefore(entry.lockedUntil))
                ? new Attempts(0, null) : entry;
            int failures = next.failures + 1;
            return new Attempts(failures, failures >= MAX_FAILURES ? now.plus(LOCK_TIME) : null);
        });
    }

    public void succeeded(String email) {
        attempts.remove(key(email));
    }

    private static String key(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private record Attempts(int failures, Instant lockedUntil) {
    }
}
