package com.payflow.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DotenvEnvironmentPostProcessorTest {

    @Test
    void parsesTheCommonDotenvForms() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String line : new String[] {
                "# comment",
                "",
                "PLAIN=value",
                "export EXPORTED=yes",
                "DOUBLE=\"quoted # not a comment\"",
                "SINGLE='single'",
                "INLINE=value # trailing note",
                "HASH_IN_VALUE=abc#def",
                "EMPTY=",
                "=no-key",
                "no-equals-sign",
        }) {
            DotenvEnvironmentPostProcessor.parseLine(line, values);
        }

        assertThat(values).containsExactly(
                Map.entry("PLAIN", "value"),
                Map.entry("EXPORTED", "yes"),
                Map.entry("DOUBLE", "quoted # not a comment"),
                Map.entry("SINGLE", "single"),
                Map.entry("INLINE", "value"),
                Map.entry("HASH_IN_VALUE", "abc#def"),
                Map.entry("EMPTY", ""));
    }

    @Test
    void fileValuesBindLikeEnvironmentVariables() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addLast(new SystemEnvironmentPropertySource(
                DotenvEnvironmentPostProcessor.PROPERTY_SOURCE_NAME,
                Map.of("PAYFLOW_SIGNUP_ENABLED", "false", "SPRING_PROFILES_ACTIVE", "local")));

        Binder binder = Binder.get(environment);
        assertThat(binder.bind("payflow.signup-enabled", Boolean.class).get()).isFalse();
        assertThat(binder.bind("spring.profiles.active", String.class).get()).isEqualTo("local");
        assertThat(environment.getProperty("PAYFLOW_SIGNUP_ENABLED")).isEqualTo("false");
    }
}
