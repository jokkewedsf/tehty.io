package com.erp.backend.jobs;

import java.util.Locale;
import java.util.Map;

/**
 * Which uploads are accepted and what they are served as. The type comes from the file's own first
 * bytes where the format has a signature, so a renamed script is not served as an image.
 */
final class FileTypes {

    private static final Map<String, String> BY_EXTENSION = Map.ofEntries(
        Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("png", "image/png"),
        Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"), Map.entry("heic", "image/heic"),
        Map.entry("pdf", "application/pdf"), Map.entry("txt", "text/plain"), Map.entry("csv", "text/csv"),
        Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
        Map.entry("doc", "application/msword"), Map.entry("xls", "application/vnd.ms-excel"),
        Map.entry("dwg", "image/vnd.dwg"), Map.entry("ifc", "application/x-step"));

    private FileTypes() {
    }

    /** The content type to store, or null when the file is not accepted or does not match its extension. */
    static String detect(String fileName, byte[] data) {
        String type = BY_EXTENSION.get(extension(fileName));
        if (type == null) return null;
        switch (type) {
            case "image/jpeg": return starts(data, 0xFF, 0xD8, 0xFF) ? type : null;
            case "image/png": return starts(data, 0x89, 'P', 'N', 'G') ? type : null;
            case "image/gif": return starts(data, 'G', 'I', 'F', '8') ? type : null;
            case "image/webp": return starts(data, 'R', 'I', 'F', 'F') && data.length > 12 && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P' ? type : null;
            case "application/pdf": return starts(data, '%', 'P', 'D', 'F') ? type : null;
            default:
                // Office files are zip packages (or old OLE files); text must not look like HTML.
                if (type.startsWith("application/vnd.openxmlformats")) return starts(data, 'P', 'K', 3, 4) ? type : null;
                if (type.startsWith("text/")) {
                    String head = new String(data, 0, Math.min(data.length, 512), java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
                    return head.contains("<html") || head.contains("<script") ? null : type;
                }
                return type;
        }
    }

    /** Images and PDFs open in the browser; everything else downloads. */
    static boolean inline(String contentType) {
        return contentType.startsWith("image/") && !contentType.equals("image/vnd.dwg") || contentType.equals("application/pdf");
    }

    static String safeName(String fileName) {
        String name = fileName == null ? "tiedosto" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (name.isEmpty()) name = "tiedosto";
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }

    private static String extension(String fileName) {
        if (fileName == null || !fileName.contains(".")) return "";
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean starts(byte[] data, int... prefix) {
        if (data.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if ((data[i] & 0xFF) != prefix[i]) return false;
        }
        return true;
    }
}
