package com.erp.backend.sms;

/** Sends one text message; returns the provider's id for it. Throws when it could not be sent. */
public interface SmsProvider {

    String send(String sender, String to, String body) throws Exception;

    String name();
}
