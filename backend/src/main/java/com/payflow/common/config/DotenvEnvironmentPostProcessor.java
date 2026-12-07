package com.payflow.common.config;

import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads a {@code .env} file (from the working directory, or its parent when the API is started from
 * {@code backend/}) so local development needs no exported variables.
 *
 * <p>Values behave exactly like environment variables: they bind with the same relaxed rules (so
 * {@code SPRING_PROFILES_ACTIVE=local} in the file selects the profile), and a variable that is set in the real
 * environment always wins over the file. This runs before Spring Boot reads {@code application.yml}, which is what
 * lets the file choose profiles.
 *
 * <p>Skipped in the {@code test} profile, and whenever {@code PAYFLOW_DOTENV_ENABLED=false}. Production images
 * set that, so a stray file in the working directory can never change a deployed configuration.
 */
public class DotenvEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /** Before config data, so the file can select profiles and feed placeholders in application.yml. */
    public static final int ORDER = ConfigDataEnvironmentPostProcessor.ORDER - 1;

    /**
     * Spring Boot applies environment-variable binding rules only to sources named like this, which is what
     * makes {@code PAYFLOW_SIGNUP_ENABLED} bind to {@code payflow.signup-enabled}.
     */
    static final String PROPERTY_SOURCE_NAME = "dotenv-" + StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;

    private static final List<Path> CANDIDATES = List.of(Path.of(".env"), Path.of("..", ".env"));

    private final Log log;

    public DotenvEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(DotenvEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (isTestRun(environment) || !environment.getProperty("payflow.dotenv.enabled", Boolean.class, true)) {
            return;
        }
        for (Path candidate : CANDIDATES) {
            if (Files.isRegularFile(candidate)) {
                load(candidate, environment);
                return;
            }
        }
    }

    private void load(Path file, ConfigurableEnvironment environment) {
        Map<String, Object> values = new LinkedHashMap<>();
        try {
            for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                parseLine(raw, values);
            }
        } catch (Exception e) {
            log.warn("Could not read " + file.toAbsolutePath().normalize() + ": " + e.getMessage());
            return;
        }
        // Real environment variables take precedence over the file.
        values.keySet().removeIf(key -> System.getenv(key) != null);

        MutablePropertySources sources = environment.getPropertySources();
        SystemEnvironmentPropertySource dotenv = new SystemEnvironmentPropertySource(PROPERTY_SOURCE_NAME, values);
        if (sources.contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            sources.addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, dotenv);
        } else {
            sources.addLast(dotenv);
        }
        log.info("Loaded " + values.size() + " variables from " + file.toAbsolutePath().normalize());
    }

    /** {@code KEY=value}, {@code export KEY=value}, quoted values, and {@code #} comments. */
    static void parseLine(String raw, Map<String, Object> into) {
        String line = raw.strip();
        if (line.isEmpty() || line.startsWith("#")) {
            return;
        }
        if (line.startsWith("export ")) {
            line = line.substring(7).strip();
        }
        int eq = line.indexOf('=');
        if (eq <= 0) {
            return;
        }
        String key = line.substring(0, eq).strip();
        String value = line.substring(eq + 1).strip();
        if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) {
            value = value.substring(1, value.length() - 1);
        } else {
            // An unquoted value ends at an inline comment: KEY=value # note
            int comment = value.indexOf(" #");
            if (comment >= 0) {
                value = value.substring(0, comment).strip();
            }
        }
        into.put(key, value);
    }

    /** Tests run with the test profile, set by {@code @ActiveProfiles} before this runs. */
    private static boolean isTestRun(ConfigurableEnvironment environment) {
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")) {
            return true;
        }
        return Binder.get(environment)
                .bind("spring.profiles.active", Bindable.listOf(String.class))
                .orElse(List.of())
                .stream()
                .anyMatch(profile -> "test".equals(profile.strip()));
    }
}
