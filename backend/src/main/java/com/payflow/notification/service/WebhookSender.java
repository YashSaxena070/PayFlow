package com.payflow.notification.service;

import com.payflow.common.config.PayflowProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;

/** Makes the HTTP call for one webhook delivery attempt. */
@Component
public class WebhookSender {

    static final String USER_AGENT = "FluxPay-Webhooks/1.0";
    private static final int MAX_BODY_BYTES = 4096;

    private final HttpClient client;
    private final PayflowProperties properties;
    private final WebhookTargetGuard guard;
    private final Clock clock;

    public WebhookSender(PayflowProperties properties, WebhookTargetGuard guard, Clock clock) {
        this.properties = properties;
        this.guard = guard;
        this.clock = clock;
        this.client = HttpClient.newBuilder()
                .connectTimeout(properties.getWebhooks().getTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /** Result of one attempt. {@code status} is null when no HTTP response was received. */
    public record Outcome(boolean success, Integer status, String body, String error, long durationMs) {
    }

    public Outcome send(String url, String secret, String payload, Map<String, String> headers) {
        long started = System.nanoTime();
        String blocked = guard.blockedReason(url);
        if (blocked != null) {
            return new Outcome(false, null, null, blocked, 0);
        }
        long timestamp = clock.instant().getEpochSecond();
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(properties.getWebhooks().getTimeout())
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", USER_AGENT)
                .header(WebhookSigner.HEADER, WebhookSigner.header(secret, timestamp, payload))
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        headers.forEach(request::header);
        try {
            HttpResponse<InputStream> response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            String body = readLimited(response.body());
            long duration = elapsedMs(started);
            int status = response.statusCode();
            boolean success = status >= 200 && status < 300;
            String error = success ? null
                    : status >= 300 && status < 400 ? "The endpoint redirected (HTTP " + status + "); redirects are not followed"
                    : "The endpoint answered HTTP " + status;
            return new Outcome(success, status, body, error, duration);
        } catch (HttpTimeoutException e) {
            return new Outcome(false, null, null, "Timed out after " + properties.getWebhooks().getTimeout().toSeconds()
                    + "s", elapsedMs(started));
        } catch (IOException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new Outcome(false, null, null, "Connection failed: " + message, elapsedMs(started));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(false, null, null, "Interrupted while sending", elapsedMs(started));
        } catch (IllegalArgumentException e) {
            return new Outcome(false, null, null, "Invalid endpoint URL", elapsedMs(started));
        }
    }

    private static String readLimited(InputStream in) throws IOException {
        try (in) {
            byte[] bytes = in.readNBytes(MAX_BODY_BYTES);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
