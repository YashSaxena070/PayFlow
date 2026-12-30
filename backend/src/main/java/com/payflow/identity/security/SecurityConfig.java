package com.payflow.identity.security;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.dto.ApiErrorResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.json.Json;
import com.payflow.common.ratelimit.RateLimitFilter;
import com.payflow.common.ratelimit.RateLimiter;
import com.payflow.common.tracing.CorrelationIdContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final List<String> ALLOWED_HEADERS = List.of("Authorization", "Content-Type", "Idempotency-Key",
            "X-Correlation-ID", "X-API-Key", "X-Client-Secret", "X-Return-Token");
    private static final List<String> EXPOSED_HEADERS = List.of("X-Correlation-ID", "Idempotent-Replayed",
            "Retry-After", "X-RateLimit-Limit", "X-RateLimit-Remaining");

    @Bean
    public PasswordEncoder passwordEncoder(PayflowProperties properties) {
        return new BCryptPasswordEncoder(properties.getSecurity().getBcryptStrength());
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                                   PrincipalService principalService, RateLimiter rateLimiter,
                                                   PayflowProperties properties) throws Exception {
        AuthenticationFilter authenticationFilter = new AuthenticationFilter(jwtService, principalService, properties);
        http
                .csrf(AbstractHttpConfigurer::disable) // bearer tokens only, no cookies
                .cors(cors -> cors.configurationSource(corsConfigurationSource(properties)))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> writeError(res, 401, ErrorCode.UNAUTHORIZED))
                        .accessDeniedHandler((req, res, ex) -> writeError(res, 403, ErrorCode.FORBIDDEN)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/", "/error", "/api/v1/health", "/actuator/health", "/actuator/health/**",
                                "/actuator/info").permitAll()
                        .requestMatchers("/docs", "/docs/**", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs",
                                "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register",
                                "/api/v1/auth/verify-email").permitAll()
                        .requestMatchers("/api/v1/public/**", "/api/v1/checkout/**", "/api/v1/webhooks/**").permitAll()
                        .requestMatchers("/actuator/prometheus").hasAuthority(AuthenticationFilter.METRICS_AUTHORITY)
                        .requestMatchers("/actuator/**").denyAll()
                        .anyRequest().authenticated())
                .addFilterBefore(authenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new RateLimitFilter(rateLimiter, properties), AuthenticationFilter.class);
        return http.build();
    }

    private CorsConfigurationSource corsConfigurationSource(PayflowProperties properties) {
        List<String> origins = properties.getSecurity().corsOriginList();

        CorsConfiguration dashboard = new CorsConfiguration();
        if (origins.contains("*")) {
            dashboard.setAllowedOriginPatterns(List.of("*"));
        } else {
            dashboard.setAllowedOrigins(origins);
        }
        dashboard.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        dashboard.setAllowedHeaders(ALLOWED_HEADERS);
        dashboard.setExposedHeaders(EXPOSED_HEADERS);
        dashboard.setAllowCredentials(false);
        dashboard.setMaxAge(3600L);

        // Checkout endpoints are authorized by the payment's client secret, so merchants may call them from
        // their own storefront origin.
        CorsConfiguration checkout = new CorsConfiguration();
        checkout.setAllowedOriginPatterns(List.of("*"));
        checkout.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        checkout.setAllowedHeaders(ALLOWED_HEADERS);
        checkout.setExposedHeaders(EXPOSED_HEADERS);
        checkout.setAllowCredentials(false);
        checkout.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/checkout/**", checkout);
        source.registerCorsConfiguration("/**", dashboard);
        return source;
    }

    private static void writeError(HttpServletResponse response, int status, ErrorCode code) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(Json.write(ApiErrorResponse.of(code.name(), code.getDefaultMessage(), List.of(),
                CorrelationIdContext.get())));
    }
}
