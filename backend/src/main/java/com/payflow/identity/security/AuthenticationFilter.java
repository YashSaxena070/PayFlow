package com.payflow.identity.security;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Authenticates {@code Authorization: Bearer <token>} where the token is either a secret API key
 * ({@code pf_test_...}/{@code pf_live_...}) or a dashboard session JWT. {@code X-API-Key} is accepted as an
 * alternative header for API keys. Requests without valid credentials continue unauthenticated and are
 * rejected by the authorization rules when the endpoint is protected.
 */
public class AuthenticationFilter extends OncePerRequestFilter {

    public static final String METRICS_AUTHORITY = "metrics:read";

    private final JwtService jwtService;
    private final PrincipalService principalService;
    private final PayflowProperties properties;

    public AuthenticationFilter(JwtService jwtService, PrincipalService principalService, PayflowProperties properties) {
        this.jwtService = jwtService;
        this.principalService = principalService;
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = extractToken(request);
        if (token != null) {
            if ("/actuator/prometheus".equals(request.getRequestURI())) {
                authenticateMetricsScraper(token);
            } else {
                Optional<AuthPrincipal> principal = token.startsWith("pf_")
                        ? principalService.fromApiKey(token)
                        : jwtService.parse(token).flatMap(principalService::fromToken);
                principal.ifPresent(p -> SecurityContextHolder.getContext().setAuthentication(new PrincipalAuthentication(p)));
            }
        }
        chain.doFilter(request, response);
    }

    private void authenticateMetricsScraper(String token) {
        String expected = properties.getSecurity().getMetricsToken();
        if (expected != null && !expected.isBlank() && Hashing.constantTimeEquals(expected, token)) {
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "metrics", null, List.of(new SimpleGrantedAuthority(METRICS_AUTHORITY))));
        }
    }

    private static String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String value = header.substring(7).strip();
            return value.isEmpty() ? null : value;
        }
        String apiKey = request.getHeader("X-API-Key");
        return apiKey == null || apiKey.isBlank() ? null : apiKey.strip();
    }
}
