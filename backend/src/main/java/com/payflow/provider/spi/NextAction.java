package com.payflow.provider.spi;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NextAction(
        NextActionType type,
        String url,
        String method,
        Map<String, String> fields,
        String sdk,
        Map<String, Object> params
) {
    public static NextAction redirect(String url) {
        return new NextAction(NextActionType.REDIRECT, url, "GET", null, null, null);
    }

    public static NextAction formPost(String url, Map<String, String> fields) {
        return new NextAction(NextActionType.FORM_POST, url, "POST", fields, null, null);
    }

    public static NextAction sdk(String sdk, Map<String, Object> params) {
        return new NextAction(NextActionType.SDK, null, null, null, sdk, params);
    }
}
