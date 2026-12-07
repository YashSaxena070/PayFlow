package com.payflow.webhook.controller;

import com.payflow.common.web.RequestContext;
import com.payflow.provider.spi.WebhookRequest;
import com.payflow.webhook.service.InboundWebhookService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Notification endpoints given to the gateways: {@code /api/v1/webhooks/{gateway}/{connectorId}} for a merchant's
 * own gateway account and {@code /api/v1/webhooks/{gateway}} for the platform account.
 */
@Hidden
@RestController
@RequestMapping("/api/v1/webhooks")
public class GatewayWebhookController {

    private static final int MAX_BODY = 512 * 1024;

    private final InboundWebhookService service;

    public GatewayWebhookController(InboundWebhookService service) {
        this.service = service;
    }

    @PostMapping("/{provider}/{connectorId}")
    public ResponseEntity<String> merchantAccount(@PathVariable String provider, @PathVariable UUID connectorId,
                                                  @RequestBody(required = false) byte[] body,
                                                  HttpServletRequest request) {
        return handle(provider, connectorId, body, request);
    }

    @PostMapping("/{provider}")
    public ResponseEntity<String> platformAccount(@PathVariable String provider,
                                                  @RequestBody(required = false) byte[] body,
                                                  HttpServletRequest request) {
        return handle(provider, null, body, request);
    }

    private ResponseEntity<String> handle(String provider, UUID connectorId, byte[] body, HttpServletRequest request) {
        if (body != null && body.length > MAX_BODY) {
            return ResponseEntity.status(413).build();
        }
        Map<String, String> headers = new HashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name.toLowerCase(Locale.ROOT), request.getHeader(name));
        }
        String contentType = request.getContentType() == null ? "" : request.getContentType();
        Map<String, String> form = new LinkedHashMap<>();
        if (contentType.toLowerCase(Locale.ROOT).startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE)) {
            request.getParameterMap().forEach((k, v) -> form.put(k, v.length > 0 ? v[0] : ""));
        }
        String raw = body == null ? "" : new String(body, StandardCharsets.UTF_8);
        String ack = service.receive(provider, connectorId, new WebhookRequest(headers, raw, form, contentType),
                RequestContext.clientIp());
        MediaType type = ack.startsWith("{") ? MediaType.APPLICATION_JSON : MediaType.TEXT_PLAIN;
        return ResponseEntity.ok().contentType(type).body(ack);
    }
}
