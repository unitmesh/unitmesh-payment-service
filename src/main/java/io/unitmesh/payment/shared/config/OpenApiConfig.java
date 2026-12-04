package io.unitmesh.payment.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI unitMeshPaymentOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("UnitMesh Payment Service API")
                        .version("1.0.0")
                        .description("Virtual accounts, configurable system & custom virtual currencies anchored on HTS (UnitMesh HTS — Hỗ Trợ Số, non-redeemable with zero real-world monetary value), immutable double-entry ledger, minting, burning, transfers, conversions, and transaction history. All monetary amounts and rates are serialized as plain decimal strings; all balance-changing endpoints require an Idempotency-Key header.")
                        .contact(new Contact()
                                .name("UnitMesh Platform")
                                .url("https://unitmesh.github.io"))
                        .license(new License()
                                .name("MIT")
                                .url("https://opensource.org/licenses/MIT")))
                .servers(List.of(
                        new Server()
                                .url("http://localhost:8080")
                                .description("UnitMesh Gateway"),
                        new Server()
                                .url("http://localhost:8082")
                                .description("Direct Payment Service")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Identity User/Delegated RS256 JWT or Platform Scoped Project RS256 JWT"))
                        .addSecuritySchemes("internalServiceToken", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-Internal-Service-Token")
                                .description("Shared internal service-to-service token authenticating /internal/v1/** endpoints"))
                        .addParameters("IdempotencyKey", new Parameter()
                                .in("header")
                                .name("Idempotency-Key")
                                .required(true)
                                .description("Client-generated unique key ensuring safe retries of balance-changing operations (24h retention; payload hash mismatch returns 409 IDEMPOTENCY_KEY_REUSED)")
                                .schema(new StringSchema().example("idem-550e8400-e29b-41d4-a716-446655440000"))));
    }
}
