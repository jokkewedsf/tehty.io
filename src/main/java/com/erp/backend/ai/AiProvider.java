package com.erp.backend.ai;

import java.util.List;

/**
 * A language model behind the AI features. Claude is the default (ClaudeProvider); another vendor
 * is added by implementing this interface and naming it in app.ai.provider. A provider returns JSON
 * that follows {@link Request#schemaJson()}; AiService checks it again before showing the draft.
 */
public interface AiProvider {

    /** The name used in app.ai.provider and in the run log. */
    String name();

    /** False when the provider has no credentials: the AI features then show as not available. */
    boolean configured();

    Response complete(Request request);

    /** One file sent with the request: an image (JPEG, PNG, GIF, WebP) or a PDF. */
    record Attachment(String mediaType, byte[] data) {
        public boolean isPdf() { return "application/pdf".equals(mediaType); }
    }

    record Request(String model, String effort, String system, String userText, List<Attachment> attachments,
                   String schemaJson, long maxTokens) {
    }

    /** {@code refused} is true when the model declined; {@code truncated} when it ran out of tokens. */
    record Response(String json, String model, boolean refused, boolean truncated, long inputTokens, long outputTokens,
                    long cacheReadTokens, long cacheWriteTokens) {
    }

    /** The provider could not be reached or answered with an error. The message is safe to show. */
    class ProviderException extends RuntimeException {
        public ProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
