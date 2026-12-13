package com.erp.backend.email;

/** Delivers one email. Throws on failure; the outbox worker retries. */
public interface EmailSender {

    void send(String recipient, String subject, String body) throws Exception;
}
