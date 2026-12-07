package com.payflow.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;

@Configuration
@EnableScheduling
public class AppConfig {

    /**
     * UTC, truncated to microseconds: the precision PostgreSQL stores. A finer instant is rounded when it is
     * saved, so a row written at 10:00:00.1234567 would read back as .123457, later than the same instant held in
     * memory. With a coarse system clock (Windows ticks every few milliseconds) a scheduler querying
     * {@code next_attempt_at <= now} in the same tick would then skip a row it had just created.
     */
    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return new MicrosecondClock(Clock.systemUTC());
    }

    /** Background jobs (outbox relay, webhook delivery, reconciliation) run on their own small pool. */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(6);
        scheduler.setThreadNamePrefix("fluxpay-job-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        return scheduler;
    }
}
