package com.erp.backend.push;

import java.util.Map;

/** Delivers one notification to one device. */
public interface PushProvider {

    enum Outcome { SENT, INVALID_TOKEN }

    Outcome send(String token, String title, String body, Map<String, String> data) throws Exception;
}
