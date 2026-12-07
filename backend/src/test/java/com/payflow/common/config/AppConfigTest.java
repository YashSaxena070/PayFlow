package com.payflow.common.config;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AppConfigTest {

    @Test
    void clockKeepsTheMicrosecondPrecisionTheDatabaseStores() {
        Clock clock = new AppConfig().clock();
        for (int i = 0; i < 1_000; i++) {
            Instant now = clock.instant();
            assertThat(now.getNano() % 1_000).as("sub-microsecond digits of %s", now).isZero();
        }
        assertThat(clock.getZone().getId()).isEqualTo("Z");
        assertThat(clock.millis()).isPositive();
    }
}
