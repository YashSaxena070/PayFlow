package com.payflow.identity.security;

import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

/** Access to the authenticated principal; every tenant scoped query takes its merchant id from here. */
public final class CurrentPrincipal {

    private CurrentPrincipal() {
    }

    public static Optional<AuthPrincipal> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return Optional.of(principal);
        }
        return Optional.empty();
    }

    public static AuthPrincipal get() {
        return find().orElseThrow(() -> new PayflowException(ErrorCode.UNAUTHORIZED));
    }

    public static UUID merchantId() {
        return get().merchantId();
    }

    /** Requires a dashboard user (not an API key) for actions that only people may take. */
    public static AuthPrincipal requireUser() {
        AuthPrincipal principal = get();
        if (!principal.isUser()) {
            throw new PayflowException(ErrorCode.FORBIDDEN, "This action requires a dashboard user session");
        }
        return principal;
    }
}
