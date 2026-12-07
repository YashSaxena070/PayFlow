package com.payflow.provider.spi;

/** A credential the merchant enters to connect a gateway. Secret fields are never returned by the API. */
public record CredentialField(String key, String label, boolean secret, boolean required, String placeholder, String help) {
}
