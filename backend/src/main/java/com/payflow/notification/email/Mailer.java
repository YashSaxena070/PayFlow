package com.payflow.notification.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

/**
 * Sends account emails (verification links, security alerts) over SMTP when SPRING_MAIL_HOST is set. Messages go
 * out after the current transaction commits and on a background thread, so a slow or failing mail server never
 * blocks or rolls back a request. Without SMTP, the local profile logs the message (links included, for
 * development); other profiles log only that nothing was sent, never the contents.
 */
@Component
public class Mailer {

    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    private final ObjectProvider<JavaMailSender> sender;
    private final TaskScheduler scheduler;
    private final String from;
    private final boolean logContents;

    public Mailer(ObjectProvider<JavaMailSender> sender, TaskScheduler scheduler, Environment environment,
                  @Value("${payflow.email.from:FluxPay <no-reply@fluxpay.local>}") String from) {
        this.sender = sender;
        this.scheduler = scheduler;
        this.from = from;
        this.logContents = environment.acceptsProfiles(Profiles.of("local"));
        if (!configured()) {
            log.warn("Email is not configured (SPRING_MAIL_HOST is empty): verification links and security alerts "
                    + "are not sent, and email verification is not enforced.");
        }
    }

    public boolean configured() {
        return sender.getIfAvailable() != null;
    }

    public void send(String to, String subject, String text) {
        Runnable task = () -> deliver(to, subject, text);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    scheduler.schedule(task, Instant.now());
                }
            });
        } else {
            scheduler.schedule(task, Instant.now());
        }
    }

    private void deliver(String to, String subject, String text) {
        JavaMailSender mail = sender.getIfAvailable();
        if (mail == null) {
            if (logContents) {
                log.info("Email (not sent, SMTP not configured) to {}: {}\n{}", to, subject, text);
            } else {
                log.warn("Email '{}' was not sent: SMTP is not configured", subject);
            }
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            mail.send(message);
        } catch (RuntimeException e) {
            log.error("Sending email '{}' failed: {}", subject, e.getMessage());
        }
    }
}
