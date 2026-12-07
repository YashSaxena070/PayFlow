package com.payflow.identity.service;

import com.payflow.identity.domain.User;
import com.payflow.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Earlier versions seeded demo accounts whose password was published in the README. If such an account still
 * exists with that password, it is disabled at startup. Restore access by setting
 * PAYFLOW_BOOTSTRAP_ADMIN_EMAIL / _PASSWORD / _RESET_PASSWORD=true for that email.
 */
@Component
@Order(10)
public class InsecureDefaultsGuard implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InsecureDefaultsGuard.class);
    private static final List<String> PUBLISHED_ACCOUNTS = List.of("admin@acme.com", "operator@acme.com",
            "analyst@acme.com", "admin@beta.com");
    private static final String PUBLISHED_PASSWORD = "password123";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactions;

    public InsecureDefaultsGuard(UserRepository users, PasswordEncoder passwordEncoder, TransactionTemplate transactions) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.transactions = transactions;
    }

    @Override
    public void run(ApplicationArguments args) {
        transactions.executeWithoutResult(status -> {
            for (User user : users.findByEmailIn(PUBLISHED_ACCOUNTS)) {
                if (user.getStatus() == User.Status.ACTIVE
                        && passwordEncoder.matches(PUBLISHED_PASSWORD, user.getPasswordHash())) {
                    user.setStatus(User.Status.DISABLED);
                    log.warn("Disabled account {}: it still used a password published with an earlier version.",
                            user.getEmail());
                }
            }
        });
    }
}
