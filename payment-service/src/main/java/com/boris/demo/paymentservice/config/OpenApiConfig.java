package com.boris.demo.paymentservice.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares that the API uses bearer JWTs, which gives Swagger UI its "Authorize" button.
 * Every operation requires the token unless it opts out (see CurrencyController).
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";

    @Bean
    OpenAPI paymentServiceOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Payment service").version("0.0.1"))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("A JWT from the issuer in JWT_ISSUER_URI. Locally: "
                                + "curl -X POST localhost:8090/default/token -d \"grant_type=client_credentials&client_id=alice&client_secret=x&scope=payments\"")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
