package com.payflow.notification.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.PayflowException;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Keeps merchant webhook URLs from reaching FluxPay's own network (SSRF): only https URLs whose host resolves to
 * public addresses are accepted. The address check runs again before every delivery, so a DNS record changed
 * after registration cannot point deliveries at an internal service. {@code payflow.webhooks.allow-private-targets}
 * lifts the restriction for local development.
 */
@Component
public class WebhookTargetGuard {

    private final PayflowProperties properties;

    public WebhookTargetGuard(PayflowProperties properties) {
        this.properties = properties;
    }

    /** Validates a URL supplied by a merchant; returns it normalized. */
    public String validate(String value) {
        URI uri = parse(value);
        checkAddresses(uri);
        return uri.toString();
    }

    /** Re-checks the resolved addresses right before sending; returns a reason when the target is not allowed. */
    public String blockedReason(String url) {
        try {
            checkAddresses(parse(url));
            return null;
        } catch (PayflowException e) {
            return e.getMessage();
        }
    }

    private URI parse(String value) {
        if (value == null || value.isBlank()) {
            throw PayflowException.validation("url is required");
        }
        String trimmed = value.strip();
        if (trimmed.length() > 1000) {
            throw PayflowException.validation("url must be at most 1000 characters");
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw PayflowException.validation("url is not a valid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        boolean allowPrivate = properties.getWebhooks().isAllowPrivateTargets();
        if (!scheme.equals("https") && !(allowPrivate && scheme.equals("http"))) {
            throw PayflowException.validation("url must use https");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw PayflowException.validation("url must include a host name");
        }
        if (uri.getUserInfo() != null) {
            throw PayflowException.validation("url must not contain credentials");
        }
        if (uri.getFragment() != null) {
            throw PayflowException.validation("url must not contain a fragment");
        }
        return uri;
    }

    private void checkAddresses(URI uri) {
        if (properties.getWebhooks().isAllowPrivateTargets()) {
            return;
        }
        String host = uri.getHost();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".localhost") || lower.endsWith(".internal")
                || lower.endsWith(".local")) {
            throw PayflowException.validation("url must point to a public host");
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw PayflowException.validation("The host " + host + " could not be resolved");
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw PayflowException.validation("url must point to a public host; " + host
                        + " resolves to a private or reserved address");
            }
        }
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            return isPublicV4(b[0] & 0xff, b[1] & 0xff, b[2] & 0xff);
        }
        if (address instanceof Inet6Address) {
            int b0 = b[0] & 0xff;
            int b1 = b[1] & 0xff;
            if ((b0 & 0xfe) == 0xfc) {
                return false; // fc00::/7 unique local
            }
            if (b0 == 0x20 && b1 == 0x01 && (b[2] & 0xff) == 0x0d && (b[3] & 0xff) == 0xb8) {
                return false; // 2001:db8::/32 documentation
            }
            boolean embedsV4 = (b0 == 0 && b1 == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b) // 64:ff9b::/96
                    || allZero(b, 0, 10) && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff // ::ffff:0:0/96
                    || allZero(b, 0, 12); // ::/96 (IPv4-compatible)
            if (embedsV4) {
                return isPublicV4(b[12] & 0xff, b[13] & 0xff, b[14] & 0xff);
            }
            return true;
        }
        return false;
    }

    private static boolean isPublicV4(int b0, int b1, int b2) {
        if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) {
            return false; // this network, private, loopback, multicast and reserved
        }
        if (b0 == 100 && b1 >= 64 && b1 <= 127) {
            return false; // carrier-grade NAT
        }
        if (b0 == 169 && b1 == 254) {
            return false; // link local, including cloud metadata services
        }
        if (b0 == 172 && b1 >= 16 && b1 <= 31) {
            return false;
        }
        if (b0 == 192 && b1 == 168) {
            return false;
        }
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) {
            return false; // IETF protocol assignments, documentation
        }
        if (b0 == 198 && (b1 == 18 || b1 == 19)) {
            return false; // benchmarking
        }
        if ((b0 == 198 && b1 == 51 && b2 == 100) || (b0 == 203 && b1 == 0 && b2 == 113)) {
            return false; // documentation
        }
        return true;
    }

    private static boolean allZero(byte[] bytes, int from, int to) {
        for (int i = from; i < to; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return true;
    }
}
