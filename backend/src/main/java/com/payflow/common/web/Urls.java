package com.payflow.common.web;

import com.payflow.common.error.PayflowException;

import java.net.URI;
import java.util.Locale;

/** Validation for URLs supplied by merchants (return URLs, websites). */
public final class Urls {

    private Urls() {
    }

    /** Returns the normalized URL or throws a validation error naming the field. */
    public static String requireHttpUrl(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.length() > 1000) {
            throw PayflowException.validation(field + " must be at most 1000 characters");
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) {
                throw PayflowException.validation(field + " must be an http(s) URL");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw PayflowException.validation(field + " must include a host");
            }
            if (uri.getUserInfo() != null) {
                throw PayflowException.validation(field + " must not contain credentials");
            }
            return trimmed;
        } catch (java.net.URISyntaxException e) {
            throw PayflowException.validation(field + " is not a valid URL");
        }
    }

    public static String encode(String value) {
        return value == null ? "" : java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static boolean isHttps(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).startsWith("https://");
    }

    /** Appends query parameters to a URL that may already have a query string. */
    public static String withQuery(String url, String query) {
        if (url == null) {
            return null;
        }
        int hash = url.indexOf('#');
        String base = hash >= 0 ? url.substring(0, hash) : url;
        String fragment = hash >= 0 ? url.substring(hash) : "";
        return base + (base.contains("?") ? "&" : "?") + query + fragment;
    }
}
