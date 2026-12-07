package com.payflow.webhook.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.common.json.Json;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Removes customer contact details and instrument data from stored gateway notifications. */
final class PayloadRedactor {

    private static final int MAX_LENGTH = 64 * 1024;
    private static final Set<String> SENSITIVE = Set.of("email", "contact", "phone", "customer_email",
            "customer_phone", "shopperemail", "telephonenumber", "vpa", "upi_id", "card", "card_number", "cardnumber",
            "cvv", "cvc", "number", "account_number", "bank_account", "ifsc", "address", "billing_details",
            "shipping_details", "customer_details", "firstname", "lastname", "name_on_card", "cardnum", "hash",
            "hmacsignature", "additionaldata");

    private PayloadRedactor() {
    }

    static String redact(String body, Map<String, String> formParams) {
        if (formParams != null && !formParams.isEmpty()) {
            Map<String, String> copy = new TreeMap<>();
            formParams.forEach((k, v) -> copy.put(k, SENSITIVE.contains(k.toLowerCase(Locale.ROOT)) ? "[redacted]" : v));
            return truncate(Json.write(copy));
        }
        JsonNode tree = Json.tree(body);
        if (tree.isMissingNode()) {
            return truncate(body == null ? "" : body);
        }
        scrub(tree);
        return truncate(Json.write(tree));
    }

    private static void scrub(JsonNode node) {
        if (node instanceof ObjectNode object) {
            Iterator<Map.Entry<String, JsonNode>> fields = object.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (SENSITIVE.contains(field.getKey().toLowerCase(Locale.ROOT))) {
                    field.setValue(Json.mapper().getNodeFactory().textNode("[redacted]"));
                } else {
                    scrub(field.getValue());
                }
            }
        } else if (node instanceof ArrayNode array) {
            array.forEach(PayloadRedactor::scrub);
        }
    }

    private static String truncate(String value) {
        return value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }
}
