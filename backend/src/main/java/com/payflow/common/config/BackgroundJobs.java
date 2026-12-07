package com.payflow.common.config;

import com.payflow.notification.service.WebhookDispatcher;
import com.payflow.outbox.service.OutboxRelay;
import com.payflow.reconciliation.service.ReconciliationJobs;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;

/**
 * Schedules FluxPay's background work using the intervals in {@code payflow.*}. Disable with
 * {@code PAYFLOW_JOBS_ENABLED=false} on instances that should only serve API traffic.
 */
@Configuration
@ConditionalOnProperty(prefix = "payflow.jobs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BackgroundJobs implements SchedulingConfigurer {

    private final OutboxRelay relay;
    private final WebhookDispatcher dispatcher;
    private final ReconciliationJobs reconciliation;
    private final PayflowProperties properties;

    public BackgroundJobs(OutboxRelay relay, WebhookDispatcher dispatcher, ReconciliationJobs reconciliation,
                          PayflowProperties properties) {
        this.relay = relay;
        this.dispatcher = dispatcher;
        this.reconciliation = reconciliation;
        this.properties = properties;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(new FixedDelayTask(relay::relayDue,
                atLeast(properties.getOutbox().getRelayInterval(), Duration.ofMillis(200)), Duration.ofSeconds(5)));
        registrar.addFixedDelayTask(new FixedDelayTask(dispatcher::dispatchDue,
                atLeast(properties.getWebhooks().getDeliveryInterval(), Duration.ofMillis(500)), Duration.ofSeconds(7)));
        if (properties.getReconciliation().isEnabled()) {
            Duration interval = atLeast(properties.getReconciliation().getInterval(), Duration.ofSeconds(15));
            registrar.addFixedDelayTask(new FixedDelayTask(reconciliation::sweepPayments, interval,
                    Duration.ofSeconds(20)));
            registrar.addFixedDelayTask(new FixedDelayTask(reconciliation::sweepRefunds, interval,
                    Duration.ofSeconds(40)));
        }
        registrar.addFixedDelayTask(new FixedDelayTask(reconciliation::pruneHistory, Duration.ofHours(6),
                Duration.ofMinutes(10)));
    }

    private static Duration atLeast(Duration value, Duration minimum) {
        return value == null || value.compareTo(minimum) < 0 ? minimum : value;
    }
}
