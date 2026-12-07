package com.payflow.merchant.service;

import java.util.UUID;

/** Published inside the transaction that creates a merchant, so dependent setup commits atomically with it. */
public record MerchantCreatedEvent(UUID merchantId) {
}
