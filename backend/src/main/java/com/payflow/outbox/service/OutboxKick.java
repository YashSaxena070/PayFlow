package com.payflow.outbox.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.notification.service.WebhookDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Relays new outbox events and sends their webhooks as soon as the transaction that wrote them commits, so the
 * scheduled relay and dispatcher can poll rarely. Polling every second kept serverless databases (Neon) from ever
 * suspending; with this, the database is only queried when there is work. Requests that arrive while a run is
 * pending share it.
 */
@Component
public class OutboxKick {

    private static final Logger log = LoggerFactory.getLogger(OutboxKick.class);

    private final ObjectProvider<OutboxRelay> relay;
    private final ObjectProvider<WebhookDispatcher> dispatcher;
    private final TaskScheduler scheduler;
    private final boolean enabled;
    private final AtomicBoolean pending = new AtomicBoolean();

    public OutboxKick(ObjectProvider<OutboxRelay> relay, ObjectProvider<WebhookDispatcher> dispatcher,
                      TaskScheduler scheduler, PayflowProperties properties) {
        this.relay = relay;
        this.dispatcher = dispatcher;
        this.scheduler = scheduler;
        this.enabled = properties.getJobs().isEnabled();
    }

    /** Runs the relay and the dispatcher after the current transaction commits (or now, outside one). */
    public void afterCommit() {
        if (!enabled) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    schedule();
                }
            });
        } else {
            schedule();
        }
    }

    private void schedule() {
        if (!pending.compareAndSet(false, true)) {
            return;
        }
        try {
            scheduler.schedule(this::run, Instant.now());
        } catch (RuntimeException e) {
            pending.set(false);
            log.warn("Could not start the outbox relay right away; the scheduled run will pick the events up", e);
        }
    }

    private void run() {
        // Cleared first: events committed while this run works trigger one more run instead of waiting for the poll.
        pending.set(false);
        relay.getObject().relayDue();
        dispatcher.getObject().dispatchDue();
    }
}
