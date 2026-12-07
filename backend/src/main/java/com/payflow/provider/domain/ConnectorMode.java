package com.payflow.provider.domain;

/** Whether a connector talks to the gateway's sandbox (TEST) or moves real money (LIVE). */
public enum ConnectorMode {
    TEST,
    LIVE
}
