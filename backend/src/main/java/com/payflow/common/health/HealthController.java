package com.payflow.common.health;

import com.payflow.common.config.PayflowProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.info.BuildProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal public liveness/readiness summary. Detailed probes live under /actuator/health. */
@RestController
@Tag(name = "Health")
public class HealthController {

    private final JdbcTemplate jdbc;
    private final PayflowProperties properties;
    private final String version;

    public HealthController(JdbcTemplate jdbc, PayflowProperties properties, ObjectProvider<BuildProperties> build) {
        this.jdbc = jdbc;
        this.properties = properties;
        BuildProperties buildProperties = build.getIfAvailable();
        this.version = buildProperties != null ? buildProperties.getVersion() : "dev";
    }

    @GetMapping({"/", "/api/v1/health"})
    @Operation(summary = "Service health", description = "Returns 200 when the API and its database are reachable.")
    public ResponseEntity<Map<String, Object>> health() {
        boolean databaseUp;
        try {
            Integer one = jdbc.queryForObject("SELECT 1", Integer.class);
            databaseUp = one != null && one == 1;
        } catch (Exception e) {
            databaseUp = false;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", databaseUp ? "UP" : "DEGRADED");
        body.put("service", "fluxpay");
        body.put("version", version);
        body.put("environment", properties.getEnvironment());
        body.put("database", databaseUp ? "UP" : "DOWN");
        body.put("time", Instant.now().toString());
        return ResponseEntity.status(databaseUp ? 200 : 503).body(body);
    }
}
