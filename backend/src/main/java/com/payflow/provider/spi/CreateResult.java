package com.payflow.provider.spi;

public record CreateResult(String providerReference, NextAction nextAction, String rawStatus) {
}
