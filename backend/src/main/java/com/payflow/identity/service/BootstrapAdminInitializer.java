package com.payflow.identity.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.Role;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.MerchantUserRepository;
import com.payflow.identity.repository.UserRepository;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.service.MerchantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * Creates the first administrator from PAYFLOW_BOOTSTRAP_ADMIN_EMAIL / PAYFLOW_BOOTSTRAP_ADMIN_PASSWORD, for
 * deployments that disable self-service sign up. Does nothing when those variables are not set.
 */
@Component
@Order(20)
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final PayflowProperties properties;
    private final UserRepository users;
    private final MerchantUserRepository memberships;
    private final MerchantService merchantService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public BootstrapAdminInitializer(PayflowProperties properties, UserRepository users,
                                     MerchantUserRepository memberships, MerchantService merchantService,
                                     PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy,
                                     TransactionTemplate transactions, Clock clock) {
        this.properties = properties;
        this.users = users;
        this.memberships = memberships;
        this.merchantService = merchantService;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        PayflowProperties.Bootstrap config = properties.getBootstrap();
        if (config.getAdminEmail() == null || config.getAdminEmail().isBlank()) {
            return;
        }
        if (config.getAdminPassword() == null || config.getAdminPassword().isBlank()) {
            log.warn("PAYFLOW_BOOTSTRAP_ADMIN_EMAIL is set without PAYFLOW_BOOTSTRAP_ADMIN_PASSWORD; skipping bootstrap admin.");
            return;
        }
        String email = User.normalizeEmail(config.getAdminEmail());
        try {
            transactions.executeWithoutResult(status -> ensureAdmin(email, config));
        } catch (PayflowException e) {
            log.error("Bootstrap admin was not created: {}", e.getMessage());
        }
    }

    private void ensureAdmin(String email, PayflowProperties.Bootstrap config) {
        Instant now = clock.instant();
        User user = users.findByEmail(email).orElse(null);
        if (user == null) {
            passwordPolicy.validate(config.getAdminPassword(), email);
            user = users.save(new User(email, passwordEncoder.encode(config.getAdminPassword()), config.getAdminName(), now));
            log.info("Created bootstrap admin account {}", email);
        } else if (config.isResetPassword()) {
            passwordPolicy.validate(config.getAdminPassword(), email);
            user.changePassword(passwordEncoder.encode(config.getAdminPassword()), now);
            user.setStatus(User.Status.ACTIVE);
            log.warn("Reset the password of bootstrap admin {}. Unset PAYFLOW_BOOTSTRAP_ADMIN_RESET_PASSWORD now.", email);
        }
        if (memberships.findByUserId(user.getId()).isEmpty()) {
            String name = config.getMerchantName() == null || config.getMerchantName().isBlank()
                    ? "My business" : config.getMerchantName().strip();
            Merchant merchant = merchantService.create(name, email, null);
            memberships.save(new MerchantUser(merchant, user, Role.ADMIN, now));
            log.info("Created merchant '{}' with {} as admin", name, email);
        }
    }
}
