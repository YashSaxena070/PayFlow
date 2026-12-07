package com.payflow.provider.spi;

import java.util.Locale;
import java.util.Map;

/**
 * An inbound gateway notification exactly as received. {@code headers} keys are lower case.
 * {@code formParams} is populated for application/x-www-form-urlencoded bodies.
 */
public record WebhookRequest(Map<String, String> headers, String body, Map<String, String> formParams, String contentType) {

    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }
}
