package com.erp.backend.publicapi;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Where a webhook may point. Only https to a public address: a webhook must not become a way to reach the
 * server's own network (loopback, private, link-local such as cloud metadata). Checked when the webhook is
 * saved and again before every delivery, because a name can be re-pointed. Tests allow local http.
 */
@Component
public class WebhookTargets {

    private final boolean allowLocal;

    public WebhookTargets(@Value("${app.webhooks.allow-local:false}") boolean allowLocal) {
        this.allowLocal = allowLocal;
    }

    public URI check(String url) {
        URI uri;
        try {
            uri = URI.create(url == null ? "" : url.strip());
        } catch (IllegalArgumentException e) {
            throw refuse("Osoite ei kelpaa.");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) throw refuse("Osoite ei kelpaa.");
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        if (!https && !(allowLocal && "http".equalsIgnoreCase(uri.getScheme()))) throw refuse("Webhookin osoitteen pitää alkaa https://.");
        if (allowLocal) return uri;
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress() || address.isAnyLocalAddress()
                    || address.isMulticastAddress() || isUniqueLocal(address) || isCarrierGrade(address)) {
                    throw refuse("Webhook ei voi osoittaa sisäverkkoon.");
                }
            }
        } catch (UnknownHostException e) {
            throw refuse("Osoitteen palvelinta ei löydy.");
        }
        return uri;
    }

    private static boolean isUniqueLocal(InetAddress address) {
        byte[] b = address.getAddress();
        return b.length == 16 && (b[0] & 0xfe) == 0xfc;
    }

    private static boolean isCarrierGrade(InetAddress address) {
        byte[] b = address.getAddress();
        return b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
    }

    private static ResponseStatusException refuse(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
