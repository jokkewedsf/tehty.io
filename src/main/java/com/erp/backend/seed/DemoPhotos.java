package com.erp.backend.seed;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Documentation photos for demo jobs, drawn as simple SVG illustrations (a site sketch per industry,
 * a caption and a "before"/"after" badge). No image files to ship and nothing to render on the server.
 */
public final class DemoPhotos {

    private static final String[] BACKGROUNDS = {"#dfe8ee", "#e6ecdf", "#efe6dc", "#e2e4ef"};
    private static final Map<String, String> BADGES = Map.of("BEFORE", "ENNEN", "AFTER", "JÄLKEEN", "DETAIL", "YKSITYISKOHTA");

    private DemoPhotos() {
    }

    public static String dataUrl(String kind, String caption, String industry, int index) {
        String background = BACKGROUNDS[Math.floorMod(index, BACKGROUNDS.length)];
        String svg = """
            <svg xmlns="http://www.w3.org/2000/svg" width="640" height="480" viewBox="0 0 640 480">
              <rect width="640" height="480" fill="%s"/>
              %s
              <rect x="0" y="404" width="640" height="76" fill="rgba(21,32,43,0.78)"/>
              <text x="24" y="450" font-family="Inter, Segoe UI, sans-serif" font-size="26" fill="#ffffff">%s</text>
              <rect x="24" y="24" rx="14" width="%d" height="36" fill="%s"/>
              <text x="40" y="49" font-family="Inter, Segoe UI, sans-serif" font-size="18" font-weight="700" fill="#ffffff">%s</text>
            </svg>
            """.formatted(background, scene(industry, kind), escape(caption),
                24 + 12 * BADGES.getOrDefault(kind, "").length(), "AFTER".equals(kind) ? "#127a52" : "#5f6b77",
                BADGES.getOrDefault(kind, ""));
        return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
    }

    /** A few shapes suggesting the trade's typical site. */
    private static String scene(String industry, String kind) {
        boolean done = "AFTER".equals(kind);
        String accent = done ? "#127a52" : "#b86a2b";
        return switch (industry == null ? "" : industry) {
            case "LVI" -> """
                <rect x="80" y="110" width="480" height="270" fill="#f7f9fa" stroke="#9aa7b4" stroke-width="4"/>
                <path d="M120 330 H520 M160 330 V170 H440 V330" stroke="%s" stroke-width="18" fill="none" stroke-linecap="round"/>
                <circle cx="300" cy="170" r="34" fill="#ffffff" stroke="%s" stroke-width="10"/>
                <rect x="250" y="250" width="100" height="70" rx="8" fill="#ffffff" stroke="#9aa7b4" stroke-width="4"/>
                """.formatted(accent, accent);
            case "SAHKO" -> """
                <rect x="190" y="90" width="260" height="300" rx="10" fill="#f7f9fa" stroke="#5f6b77" stroke-width="5"/>
                %s
                <path d="M230 380 C230 430 410 430 410 380" stroke="%s" stroke-width="8" fill="none"/>
                """.formatted(breakers(accent), accent);
            case "RAKENNUS" -> """
                <rect x="60" y="300" width="520" height="80" fill="#c9b49a"/>
                <path d="M120 300 V160 L320 80 L520 160 V300" fill="%s" stroke="#5f6b77" stroke-width="5"/>
                <rect x="200" y="200" width="70" height="100" fill="#f7f9fa"/><rect x="370" y="200" width="70" height="60" fill="#f7f9fa"/>
                """.formatted(done ? "#e9eef2" : "#d8cfc4");
            default -> """
                <rect x="140" y="100" width="360" height="290" fill="#f7f9fa" stroke="#5f6b77" stroke-width="5"/>
                <rect x="180" y="140" width="80" height="60" fill="%s"/><rect x="280" y="140" width="80" height="60" fill="#cfd8df"/>
                <rect x="380" y="140" width="80" height="60" fill="#cfd8df"/><rect x="180" y="230" width="80" height="60" fill="#cfd8df"/>
                <rect x="280" y="230" width="80" height="60" fill="%s"/><rect x="290" y="320" width="60" height="70" fill="#9aa7b4"/>
                """.formatted(accent, accent);
        };
    }

    private static String breakers(String accent) {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            rows.append("<rect x=\"").append(225 + (i % 3) * 65).append("\" y=\"").append(130 + (i / 3) * 110)
                .append("\" width=\"44\" height=\"80\" rx=\"4\" fill=\"").append(i == 2 ? accent : "#cfd8df").append("\"/>");
        }
        return rows.toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
