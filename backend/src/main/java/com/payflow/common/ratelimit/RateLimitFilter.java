package com.payflow.common.ratelimit;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.dto.ApiErrorResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.json.Json;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.AuthPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Applies per-client request budgets: sign-in and sign-up per IP address, public checkout endpoints per IP
 * address, and the authenticated API per user or API key. Gateway webhooks are never limited.
 * Registered inside the security filter chain (after authentication), not as a servlet filter.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final PayflowProperties properties;

    public RateLimitFilter(RateLimiter limiter, PayflowProperties properties) {
        this.limiter = limiter;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !properties.getRateLimit().isEnabled()
                || "OPTIONS".equalsIgnoreCase(request.getMethod())
                || !path.startsWith("/api/")
                || path.startsWith("/api/v1/webhooks/")
                || path.equals("/api/v1/health");
    }

    /**
     * The client's IP for rate limiting: the configured trusted header when the edge proxy set a valid IP in it,
     * else the connection's address. Never the raw X-Forwarded-For, whose first value the client controls.
     */
    private String clientIp(HttpServletRequest request) {
        String header = properties.getSecurity().getClientIpHeader();
        if (header != null && !header.isBlank()) {
            String value = request.getHeader(header.strip());
            if (value != null) {
                String ip = value.split(",")[0].strip();
                if (IP_LITERAL.matcher(ip).matches()) {
                    return ip;
                }
            }
        }
        return request.getRemoteAddr();
    }

    private static final java.util.regex.Pattern IP_LITERAL =
            java.util.regex.Pattern.compile("^(?:\\d{1,3}(?:\\.\\d{1,3}){3}|[0-9A-Fa-f:]{2,39})$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        PayflowProperties.RateLimit config = properties.getRateLimit();
        String key;
        int limit;
        if (path.startsWith("/api/v1/auth/login") || path.startsWith("/api/v1/auth/register")
                || path.startsWith("/api/v1/auth/verify-email") || path.startsWith("/api/v1/auth/mfa/")) {
            key = "auth:" + clientIp(request);
            limit = config.getAuthRequestsPerMinute();
        } else if (path.startsWith("/api/v1/checkout/") || path.startsWith("/api/v1/public/")) {
            key = "public:" + clientIp(request);
            limit = config.getPublicRequestsPerMinute();
        } else {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
                key = "api:" + principal.actorId();
            } else {
                key = "anon:" + clientIp(request);
            }
            limit = config.getApiRequestsPerMinute();
        }

        RateLimiter.Decision decision = limiter.tryConsume(key, limit);
        response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
        if (!decision.allowed()) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(Json.write(ApiErrorResponse.of(ErrorCode.RATE_LIMIT_EXCEEDED.name(),
                    "Too many requests. Retry after " + decision.retryAfterSeconds() + " seconds.", List.of(),
                    CorrelationIdContext.get())));
            return;
        }
        chain.doFilter(request, response);
    }
}
