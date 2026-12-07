package com.payflow.provider.spi;

/** Where a connector's credentials come from. */
public enum CredentialSource {
    /** Stored by the merchant, encrypted. */
    MERCHANT,
    /** The platform operator's gateway account, from environment variables. */
    PLATFORM,
    NONE
}
