package com.payflow.identity.security;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class PrincipalAuthentication extends AbstractAuthenticationToken {

    private final AuthPrincipal principal;

    public PrincipalAuthentication(AuthPrincipal principal) {
        super(principal.permissions().stream().map(SimpleGrantedAuthority::new).toList());
        this.principal = principal;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public AuthPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return principal.actorLabel();
    }
}
