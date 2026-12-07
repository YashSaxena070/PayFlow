package com.payflow.routing.engine;

/** Finished attempts of one connector in the success-rate window. */
public record ConnectorStats(long attempts, long successes) {

    public static final ConnectorStats NONE = new ConnectorStats(0, 0);

    public Double rate() {
        return attempts == 0 ? null : (double) successes / attempts;
    }
}
