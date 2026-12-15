package com.erp.backend.push;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The files iPhone and Android check before opening a company's Kenttä link (e.g. the "Yhdistä puhelin"
 * QR code, https://yritys.tehty.io/yhdista/) in the app instead of the browser. Filled from settings once
 * the apps exist: APP_IOS_APP_ID (TEAMID.bundle.id), APP_ANDROID_PACKAGE and APP_ANDROID_SHA256 (comma-separated).
 */
@RestController
public class AppLinksController {

    private final String iosAppId;
    private final String androidPackage;
    private final List<String> androidFingerprints;

    public AppLinksController(@Value("${app.mobile.ios-app-id:}") String iosAppId, @Value("${app.mobile.android-package:}") String androidPackage,
                              @Value("${app.mobile.android-sha256:}") String androidSha256) {
        this.iosAppId = iosAppId.trim();
        this.androidPackage = androidPackage.trim();
        this.androidFingerprints = Arrays.stream(androidSha256.split(",")).map(String::trim).filter((f) -> !f.isEmpty()).toList();
    }

    @GetMapping(value = {"/.well-known/apple-app-site-association", "/apple-app-site-association"}, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> apple() {
        if (iosAppId.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("applinks", Map.of("details", List.of(Map.of("appIDs", List.of(iosAppId),
            "components", List.of(Map.of("/", "/yhdista/*"), Map.of("/", "/yhdista")))))));
    }

    @GetMapping(value = "/.well-known/assetlinks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<Map<String, Object>>> android() {
        if (androidPackage.isEmpty() || androidFingerprints.isEmpty()) return ResponseEntity.notFound().build();
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(Map.of("relation", List.of("delegate_permission/common.handle_all_urls"),
            "target", Map.of("namespace", "android_app", "package_name", androidPackage, "sha256_cert_fingerprints", androidFingerprints)));
        return ResponseEntity.ok(out);
    }
}
