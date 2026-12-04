package io.unitmesh.payment.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI unitMeshPaymentOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("UnitMesh Payment Service API")
                        .version("1.0.0")
                        .description("Virtual accounts, configurable system & custom currencies, immutable double-entry ledger, minting, burning, transfers, conversions, and transaction history."))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Identity User/Delegated JWT or Platform Scoped Project JWT"))
                        .addParameters("IdempotencyKey", new Parameter()
                                .in("header")
                                .name("Idempotency-Key")
                                .required(true)
                                .description("Client-generated unique key ensuring safe retries of balance-changing operations (retained 24h)")
                                .schema(new StringSchema().example("idem-550e8400-e29b-41d4-a716-446655440000"))));
    }
}
