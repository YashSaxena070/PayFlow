package com.payflow.common.jobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Cluster-wide mutual exclusion for scheduled jobs, backed by the {@code job_locks} table, so that a job
 * runs on one instance at a time when FluxPay is scaled horizontally.
 */
@Component
public class JobLockService {

    private static final Logger log = LoggerFactory.getLogger(JobLockService.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final String instanceId;

    public JobLockService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.instanceId = hostName() + ":" + UUID.randomUUID().toString().substring(0, 8);
    }

    public boolean tryAcquire(String name, Duration ttl) {
        Instant now = clock.instant();
        OffsetDateTime until = OffsetDateTime.ofInstant(now.plus(ttl), ZoneOffset.UTC);
        int updated = jdbc.update(
                "UPDATE job_locks SET locked_until = ?, locked_by = ? WHERE name = ? AND (locked_until < ? OR locked_by = ?)",
                until, instanceId, name, OffsetDateTime.ofInstant(now, ZoneOffset.UTC), instanceId);
        if (updated == 1) {
            return true;
        }
        try {
            jdbc.update("INSERT INTO job_locks (name, locked_until, locked_by) VALUES (?, ?, ?)", name, until, instanceId);
            return true;
        } catch (DataIntegrityViolationException alreadyHeld) {
            return false;
        }
    }

    public void release(String name) {
        jdbc.update("UPDATE job_locks SET locked_until = ? WHERE name = ? AND locked_by = ?",
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), name, instanceId);
    }

    /** Runs the task if this instance obtains the lock; failures are logged, never propagated to the scheduler. */
    public void runExclusively(String name, Duration ttl, Runnable task) {
        if (!tryAcquire(name, ttl)) {
            return;
        }
        try {
            task.run();
        } catch (RuntimeException e) {
            log.error("Scheduled job {} failed", name, e);
        } finally {
            release(name);
        }
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "instance";
        }
    }
}
