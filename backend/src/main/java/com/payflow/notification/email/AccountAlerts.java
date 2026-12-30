package com.payflow.notification.email;

import com.payflow.common.config.PayflowProperties;
import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.Role;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.MerchantUserRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Security alerts sent to a merchant's admins when something an attacker would want changes: gateway keys,
 * two-factor authentication, passwords. The messages never contain secrets.
 */
@Component
public class AccountAlerts {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    private final Mailer mailer;
    private final MerchantUserRepository memberships;
    private final PayflowProperties properties;
    private final Clock clock;

    public AccountAlerts(Mailer mailer, MerchantUserRepository memberships, PayflowProperties properties, Clock clock) {
        this.mailer = mailer;
        this.memberships = memberships;
        this.properties = properties;
        this.clock = clock;
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public void gatewayKeysChanged(UUID merchantId, String gateway, String actor, boolean removed) {
        String what = removed ? "removed" : "changed";
        toAdmins(merchantId, "Your " + gateway + " keys were " + what + " on FluxPay",
                "The " + gateway + " gateway keys for your FluxPay account were " + what + " by " + actor
                        + " on " + now() + ".\n\n"
                        + (removed ? "Payments no longer route to " + gateway + " until keys are added again.\n\n"
                        : "Payments now go to the " + gateway + " account these keys belong to.\n\n")
                        + "If this wasn't you or your team, sign in now, change your password, turn on two-factor "
                        + "authentication and check the keys under Connectors: " + link("/connectors"));
    }

    public void mfaChanged(User user, boolean enabled) {
        mailer.send(user.getEmail(), "Two-factor authentication was turned " + (enabled ? "on" : "off"),
                "Two-factor authentication was turned " + (enabled ? "on" : "off") + " for your FluxPay account on "
                        + now() + ".\n\nIf this wasn't you, change your password now: " + link("/settings/security"));
    }

    public void passwordChanged(User user) {
        mailer.send(user.getEmail(), "Your FluxPay password was changed",
                "The password for your FluxPay account was changed on " + now() + ".\n\n"
                        + "If this wasn't you, contact your FluxPay admin right away.");
    }

    private void toAdmins(UUID merchantId, String subject, String text) {
        Set<String> to = new LinkedHashSet<>();
        for (MerchantUser m : memberships.findByMerchantId(merchantId)) {
            if (m.getRole() == Role.ADMIN && m.getUser().getStatus() == User.Status.ACTIVE) {
                to.add(m.getUser().getEmail());
            }
        }
        to.forEach(email -> mailer.send(email, subject, text));
    }

    private String now() {
        return TIME.format(clock.instant());
    }

    private String link(String path) {
        return properties.getCheckoutUrl() + path;
    }
}
