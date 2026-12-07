package com.payflow.common.config;

import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prepares the database settings once application.yml and the active profiles have been read.
 *
 * <ol>
 *   <li>Converts platform style {@code postgres://user:pass@host:port/db} URLs (Render, Railway, Heroku, Neon,
 *       Supabase) into JDBC URLs with the credentials split out.</li>
 *   <li>When {@code payflow.dev.embedded-database-fallback} is true (the {@code local} profile only), falls back
 *       to an in-memory database if the configured PostgreSQL server is not reachable, so a developer can start
 *       the API without Docker. Other profiles never fall back: an unreachable database fails startup.</li>
 * </ol>
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final Pattern PLATFORM_PG_URL = Pattern.compile("^(postgres|postgresql)://.+", Pattern.CASE_INSENSITIVE);
    private static final Pattern JDBC_PG_HOST = Pattern.compile("^jdbc:postgresql://([^/:?]+)(?::(\\d+))?.*", Pattern.CASE_INSENSITIVE);
    private static final String H2_FALLBACK_URL =
            "jdbc:h2:mem:fluxpay;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";

    private final Log log;

    public DatabaseUrlEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(DatabaseUrlEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        normalizeDatabaseUrl(environment);
        if (environment.getProperty("payflow.dev.embedded-database-fallback", Boolean.class, false)) {
            applyLocalDatabaseFallback(environment);
        }
    }

    private void normalizeDatabaseUrl(ConfigurableEnvironment environment) {
        String url = environment.getProperty("DATABASE_URL");
        if (url == null || url.isBlank() || !PLATFORM_PG_URL.matcher(url.strip()).matches()) {
            return;
        }
        try {
            URI uri = URI.create(url.strip());
            int port = uri.getPort() > 0 ? uri.getPort() : 5432;
            String path = uri.getPath() == null || uri.getPath().isBlank() ? "/postgres" : uri.getPath();
            String query = uri.getQuery();
            StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost()).append(':').append(port).append(path);
            if (query != null && !query.isBlank()) {
                jdbc.append('?').append(query);
            } else if (!isLocalHost(uri.getHost())) {
                jdbc.append("?sslmode=require");
            }
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("spring.datasource.url", jdbc.toString());
            if (uri.getUserInfo() != null) {
                String[] parts = uri.getUserInfo().split(":", 2);
                props.put("spring.datasource.username", decode(parts[0]));
                if (parts.length > 1) {
                    props.put("spring.datasource.password", decode(parts[1]));
                }
            }
            environment.getPropertySources().addFirst(new MapPropertySource("normalizedDatabaseUrl", props));
            log.info("Converted platform DATABASE_URL to JDBC form for host " + uri.getHost() + ":" + port);
        } catch (Exception e) {
            log.error("DATABASE_URL could not be parsed: " + e.getMessage());
        }
    }

    private void applyLocalDatabaseFallback(ConfigurableEnvironment environment) {
        String url = environment.getProperty("spring.datasource.url", "");
        Matcher matcher = JDBC_PG_HOST.matcher(url);
        if (!matcher.matches()) {
            return;
        }
        String host = matcher.group(1);
        int port = matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : 5432;
        if (isReachable(host, port)) {
            return;
        }
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("spring.datasource.url", H2_FALLBACK_URL);
        props.put("spring.datasource.username", "sa");
        props.put("spring.datasource.password", "");
        environment.getPropertySources().addFirst(new MapPropertySource("localDatabaseFallback", props));
        log.warn("PostgreSQL at " + host + ":" + port + " is not reachable. The local profile is using an in-memory "
                + "H2 database instead; data will be lost when the process stops. Start PostgreSQL "
                + "(docker compose up -d postgres) or fix DATABASE_URL to persist data.");
    }

    private static boolean isReachable(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 700);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isLocalHost(String host) {
        return host == null || host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1");
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
