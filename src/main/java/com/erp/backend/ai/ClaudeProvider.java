package com.erp.backend.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaBase64ImageSource;
import com.anthropic.models.beta.messages.BetaBase64PdfSource;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Claude through the official Anthropic Java SDK. The draft's shape is enforced with structured
 * outputs (output_config.format); if Claude declines a request, the server-side fallback beta lets
 * the API retry it on another model. API data is not used to train models under Anthropic's
 * commercial terms. Configure with ANTHROPIC_API_KEY (and optionally app.ai.anthropic.base-url).
 */
@Component
public class ClaudeProvider implements AiProvider {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String apiKey;
    private final String baseUrl;
    private final Duration timeout;
    private volatile AnthropicClient client;

    public ClaudeProvider(@Value("${app.ai.anthropic.api-key:}") String apiKey,
                          @Value("${app.ai.anthropic.base-url:}") String baseUrl,
                          @Value("${app.ai.timeout-seconds:180}") long timeoutSeconds) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    @Override
    public String name() {
        return "claude";
    }

    @Override
    public boolean configured() {
        return !apiKey.isEmpty();
    }

    @Override
    public Response complete(Request request) {
        List<BetaContentBlockParam> blocks = new ArrayList<>();
        for (Attachment attachment : request.attachments()) {
            String data = Base64.getEncoder().encodeToString(attachment.data());
            if (attachment.isPdf()) {
                blocks.add(BetaContentBlockParam.ofDocument(BetaBase64PdfSource.builder().data(data).build()));
            } else {
                blocks.add(BetaContentBlockParam.ofImage(BetaBase64ImageSource.builder()
                    .data(data).mediaType(BetaBase64ImageSource.MediaType.of(attachment.mediaType())).build()));
            }
        }
        blocks.add(BetaContentBlockParam.ofText(request.userText()));

        MessageCreateParams params = MessageCreateParams.builder()
            .model(request.model())
            .maxTokens(request.maxTokens())
            .system(request.system())
            .outputConfig(BetaOutputConfig.builder()
                .effort(BetaOutputConfig.Effort.of(request.effort()))
                .format(BetaJsonOutputFormat.builder().schema(schema(request.schemaJson())).build())
                .build())
            .addUserMessageOfContentBlockParams(blocks)
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .build();

        BetaMessage message;
        try {
            message = client().beta().messages().create(params);
        } catch (RateLimitException e) {
            throw new ProviderException("Tekoälypalvelu on juuri nyt ruuhkainen. Yritä hetken päästä uudelleen.", e);
        } catch (AnthropicServiceException e) {
            throw new ProviderException("Tekoälypalvelu palautti virheen (" + e.statusCode() + ").", e);
        } catch (RuntimeException e) {
            throw new ProviderException("Tekoälypalveluun ei saatu yhteyttä.", e);
        }

        StringBuilder text = new StringBuilder();
        message.content().forEach((block) -> block.text().ifPresent((t) -> text.append(t.text())));
        BetaStopReason stop = message.stopReason().orElse(null);
        var usage = message.usage();
        return new Response(text.toString(), message.model().asString(),
            BetaStopReason.REFUSAL.equals(stop), BetaStopReason.MAX_TOKENS.equals(stop),
            usage.inputTokens(), usage.outputTokens(),
            usage.cacheReadInputTokens().orElse(0L), usage.cacheCreationInputTokens().orElse(0L));
    }

    private static BetaJsonOutputFormat.Schema schema(String schemaJson) {
        Map<String, Object> map;
        try {
            map = JSON.readValue(schemaJson, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            throw new IllegalStateException("Invalid AI schema", e);
        }
        BetaJsonOutputFormat.Schema.Builder builder = BetaJsonOutputFormat.Schema.builder();
        map.forEach((key, value) -> builder.putAdditionalProperty(key, JsonValue.from(value)));
        return builder.build();
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(timeout);
                    if (!baseUrl.isEmpty()) builder.baseUrl(baseUrl);
                    client = builder.build();
                }
            }
        }
        return client;
    }
}
