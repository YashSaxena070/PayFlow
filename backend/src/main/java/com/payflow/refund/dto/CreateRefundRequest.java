package com.payflow.refund.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** @param amount amount to refund in minor units; omit to refund everything still refundable */
public record CreateRefundRequest(@Positive Long amount, @Size(max = 255) String reason) {
}
