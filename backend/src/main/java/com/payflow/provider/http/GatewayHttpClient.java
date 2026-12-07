package com.payflow.provider.http;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;

/**
 * The single HTTP client every gateway adapter uses: bounded timeouts, no redirects, failures classified into
 * {@link GatewayErrorKind}, and a latency timer per gateway and operation. Request and response bodies are never
 * logged because they can contain customer data.
 */
@Component
public class GatewayHttpClient {

    private static final Logger log = LoggerFactory.getLogger(GatewayHttpClient.class);

    private final HttpClient client;
    private final Duration readTimeout;
    private final MeterRegistry meters;

    public GatewayHttpClient(PayflowProperties properties, ObjectProvider<MeterRegistry> meters) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(properties.getGateway().getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.readTimeout = properties.getGateway().getReadTimeout();
        this.meters = meters.getIfAvailable();
    }

    public HttpResult send(GatewayCode gateway, String operation, HttpRequest.Builder builder) {
        HttpRequest request = builder
                .timeout(readTimeout)
                .header("User-Agent", "FluxPay/2.0")
                .header("X-Request-ID", CorrelationIdContext.get())
                .build();
        long started = System.nanoTime();
        String outcome = "error";
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            outcome = String.valueOf(response.statusCode());
            long latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            log.debug("{} {} {} -> {} in {} ms", gateway.code(), operation, request.method(), response.statusCode(), latency);
            return new HttpResult(gateway, operation, response.statusCode(), response.body(), response.headers(), latency);
        } catch (HttpConnectTimeoutException e) {
            outcome = "connect_timeout";
            throw new GatewayException(gateway, GatewayErrorKind.CONNECT_FAILURE,
                    gateway.code() + " did not accept the connection in time", null, null, e);
        } catch (HttpTimeoutException e) {
            outcome = "timeout";
            throw new GatewayException(gateway, GatewayErrorKind.TIMEOUT,
                    gateway.code() + " did not respond within " + readTimeout.toSeconds() + "s", null, null, e);
        } catch (ConnectException e) {
            outcome = "connect_failure";
            throw new GatewayException(gateway, GatewayErrorKind.CONNECT_FAILURE,
                    gateway.code() + " could not be reached", null, null, e);
        } catch (IOException e) {
            outcome = "network";
            throw new GatewayException(gateway, GatewayErrorKind.NETWORK,
                    "Network error talking to " + gateway.code(), null, null, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            outcome = "interrupted";
            throw new GatewayException(gateway, GatewayErrorKind.NETWORK, "Interrupted while calling " + gateway.code(),
                    null, null, e);
        } finally {
            if (meters != null) {
                Timer.builder("fluxpay.gateway.requests")
                        .description("Calls from FluxPay to payment gateways")
                        .tag("gateway", gateway.code())
                        .tag("operation", operation)
                        .tag("outcome", outcome)
                        .register(meters)
                        .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
            }
        }
    }

    public static String form(Map<String, String> fields) {
        StringJoiner joiner = new StringJoiner("&");
        fields.forEach((k, v) -> {
            if (v != null) {
                joiner.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8));
            }
        });
        return joiner.toString();
    }

    public static String basicAuth(String username, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    public static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
