package com.payflow.checkout.dto;

/** @param paymentMethod method the customer picked, when the merchant let the customer choose */
public record RetryRequest(String paymentMethod) {
}
