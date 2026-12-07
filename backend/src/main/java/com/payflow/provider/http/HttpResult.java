package com.payflow.provider.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.json.Json;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;

import java.net.http.HttpHeaders;

public record HttpResult(GatewayCode gateway, String operation, int status, String body, HttpHeaders headers,
                         long latencyMs) {

    public boolean ok() {
        return status >= 200 && status < 300;
    }

    public JsonNode json() {
        return Json.tree(body);
    }

    /** Returns the parsed JSON body of a successful response, or throws a classified {@link GatewayException}. */
    public JsonNode requireJson() {
        requireSuccess();
        JsonNode node = json();
        if (node.isMissingNode()) {
            throw new GatewayException(gateway, GatewayErrorKind.UNEXPECTED_RESPONSE,
                    gateway.code() + " returned a response that is not JSON (" + operation + ")", status, null, null);
        }
        return node;
    }

    public HttpResult requireSuccess() {
        if (ok()) {
            return this;
        }
        JsonNode node = json();
        String providerCode = firstText(node, "error.code", "code", "errorCode", "error_code", "error.reason");
        String message = firstText(node, "error.message", "error.description", "message", "errorMessage",
                "error_description", "msg");
        GatewayErrorKind kind;
        if (status == 401 || status == 403) {
            kind = GatewayErrorKind.AUTHENTICATION;
        } else if (status == 429) {
            kind = GatewayErrorKind.RATE_LIMITED;
        } else if (status >= 500) {
            kind = GatewayErrorKind.SERVER_ERROR;
        } else {
            kind = GatewayErrorKind.INVALID_REQUEST;
        }
        String safeMessage = gateway.code() + " " + operation + " failed (HTTP " + status + ")"
                + (message != null ? ": " + truncate(message) : "");
        throw new GatewayException(gateway, kind, safeMessage, status, providerCode, null);
    }

    private static String firstText(JsonNode node, String... paths) {
        if (node == null || node.isMissingNode()) {
            return null;
        }
        for (String path : paths) {
            JsonNode current = node;
            for (String part : path.split("\\.")) {
                current = current == null ? null : current.get(part);
            }
            if (current != null && current.isValueNode() && !current.asText().isBlank()) {
                return current.asText();
            }
        }
        return null;
    }

    private static String truncate(String value) {
        return value.length() > 300 ? value.substring(0, 300) : value;
    }
}
