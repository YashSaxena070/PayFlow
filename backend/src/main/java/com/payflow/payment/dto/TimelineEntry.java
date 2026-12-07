package com.payflow.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/** One line of a payment's history: attempts, gateway notifications, events sent, refunds and cases. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TimelineEntry(Instant at, String kind, String title, String detail, String status, String reference) {
}
