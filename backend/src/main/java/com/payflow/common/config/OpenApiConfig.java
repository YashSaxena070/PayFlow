package com.payflow.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI fluxpayOpenApi(PayflowProperties properties) {
        String description = """
                FluxPay routes each payment to the best eligible gateway (Stripe, Razorpay, Cashfree, PayU, Adyen), \
                fails over when a gateway cannot start the payment, and keeps one consistent payment, refund and \
                webhook model across all of them.

                Authenticate server-to-server calls with a secret API key: `Authorization: Bearer pf_test_...`. \
                Every POST that creates money movement requires an `Idempotency-Key` header.""";
        return new OpenAPI()
                .info(new Info().title("FluxPay API").version("v1").description(description))
                .servers(List.of(new Server().url(properties.getPublicApiUrl())))
                .components(new Components()
                        .addSecuritySchemes("apiKey", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .description("Secret API key (pf_test_... or pf_live_...)"))
                        .addSecuritySchemes("dashboardToken", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("Dashboard session token from /api/v1/auth/login")))
                .addSecurityItem(new SecurityRequirement().addList("apiKey"))
                .addSecurityItem(new SecurityRequirement().addList("dashboardToken"));
    }
}
