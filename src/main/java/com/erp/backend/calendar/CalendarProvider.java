package com.erp.backend.calendar;

import java.time.Instant;
import java.util.List;

/**
 * One calendar service (Google, Microsoft). The sync code only uses this interface, so adding a
 * provider means one new class. Every method may throw {@link ProviderException}.
 */
public interface CalendarProvider {

    CalendarRows.Provider id();

    /** False when the service's client id and secret are not set; the provider is then hidden as "not available". */
    boolean configured();

    String authorizationUrl(String state, String redirectUri);

    Tokens exchange(String code, String redirectUri);

    Tokens refresh(String refreshToken);

    /** Creates the event when {@code externalId} is null, otherwise updates it. Returns the event's id. */
    String upsert(String accessToken, String externalId, CalendarEvent event);

    void delete(String accessToken, String externalId);

    /** Busy times in the user's calendar, leaving out free (transparent) events and the given event ids. */
    List<Busy> busy(String accessToken, Instant from, Instant to, java.util.Set<String> ownEventIds);

    void revoke(String accessToken);

    /** Tokens from the provider. {@code refreshToken} may be null on refresh (keep the old one). */
    record Tokens(String accessToken, String refreshToken, Instant expiresAt, String email) {
    }

    record Busy(Instant start, Instant end) {
    }

    /** A provider refused or failed. {@code reconnect} means the user must sign in again. */
    class ProviderException extends RuntimeException {
        private final int status;
        private final boolean reconnect;

        public ProviderException(String message, int status, boolean reconnect) {
            super(message);
            this.status = status;
            this.reconnect = reconnect;
        }

        public int status() {
            return status;
        }

        public boolean reconnect() {
            return reconnect;
        }
    }
}
