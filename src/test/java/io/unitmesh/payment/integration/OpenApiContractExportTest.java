package io.unitmesh.payment.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exports authoritative OpenAPI 3.0.x specifications when -Dunitmesh.export-openapi=true
 * and guards against accidental API contract drift by comparing runtime /v3/api-docs.yaml
 * against committed docs/openapi/openapi.yaml.
 */
class OpenApiContractExportTest extends AbstractIntegrationTest {

    private static final Path OPENAPI_DIR = Path.of("docs", "openapi");
    private static final Path OPENAPI_JSON = OPENAPI_DIR.resolve("openapi.json");
    private static final Path OPENAPI_YAML = OPENAPI_DIR.resolve("openapi.yaml");

    @Test
    void openApiSpecIsValidAndMatchesCommittedSnapshot() throws Exception {
        MvcResult jsonResult = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();
        String rawJson = jsonResult.getResponse().getContentAsString(StandardCharsets.UTF_8);

        MvcResult yamlResult = mockMvc.perform(get("/v3/api-docs.yaml"))
                .andExpect(status().isOk())
                .andReturn();
        String rawYaml = yamlResult.getResponse().getContentAsString(StandardCharsets.UTF_8);

        // Pretty-print JSON deterministically
        JsonNode root = objectMapper.readTree(rawJson);
        String prettyJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";

        // Validate OpenAPI 3.0.x metadata, servers, security schemes, and parameters
        assertThat(root.path("openapi").asText()).startsWith("3.0.");
        assertThat(root.path("info").path("title").asText()).isEqualTo("UnitMesh Payment Service API");
        assertThat(root.path("info").path("license").path("name").asText()).isEqualTo("MIT");
        assertThat(root.path("info").path("contact").path("url").asText()).isEqualTo("https://unitmesh.github.io");
        assertThat(root.path("servers").size()).isGreaterThanOrEqualTo(2);
        assertThat(root.path("components").path("securitySchemes").has("bearerAuth")).isTrue();
        assertThat(root.path("components").path("securitySchemes").has("internalServiceToken")).isTrue();
        assertThat(root.path("components").path("parameters").has("IdempotencyKey")).isTrue();

        // Validate all required Payment Service paths exist
        JsonNode paths = root.path("paths");
        List<String> requiredPaths = List.of(
                "/api/v1/accounts",
                "/api/v1/accounts/{id}",
                "/api/v1/accounts/{id}/close",
                "/api/v1/accounts/{id}/transactions",
                "/api/v1/currencies",
                "/api/v1/currencies/{id}",
                "/api/v1/currencies/{code}/rate",
                "/api/v1/currencies/{code}/rates/history",
                "/api/v1/mint",
                "/api/v1/mint/limits",
                "/api/v1/burn",
                "/api/v1/transfers",
                "/api/v1/conversions/quote",
                "/api/v1/conversions",
                "/api/v1/transactions",
                "/api/v1/transactions/{reference}",
                "/api/v1/admin/currencies",
                "/api/v1/admin/currencies/{id}",
                "/api/v1/admin/currencies/rates",
                "/api/v1/admin/accounts",
                "/api/v1/admin/accounts/{id}/freeze",
                "/api/v1/admin/accounts/{id}/unfreeze",
                "/api/v1/admin/accounts/{id}/close",
                "/api/v1/admin/minting-policies",
                "/api/v1/admin/minting-policies/{id}",
                "/api/v1/admin/ledger/transactions",
                "/api/v1/admin/ledger/transactions/{id}/entries",
                "/api/v1/admin/ledger/transactions/{id}/reverse",
                "/api/v1/admin/ledger/adjustments",
                "/api/v1/admin/ledger/rebuild-projections",
                "/api/v1/admin/stats",
                "/api/v1/admin/audit-logs",
                "/api/v1/admin/payment/audit-logs",
                "/internal/v1/events/{eventType}",
                "/internal/v1/project-accounts"
        );
        for (String required : requiredPaths) {
            assertThat(paths.has(required))
                    .as("Expected OpenAPI path: %s", required)
                    .isTrue();
        }

        String normalizedYaml = rawYaml.endsWith("\n") ? rawYaml : rawYaml + "\n";

        if (Boolean.parseBoolean(System.getProperty("unitmesh.export-openapi", "false"))) {
            Files.createDirectories(OPENAPI_DIR);
            Files.writeString(OPENAPI_JSON, prettyJson, StandardCharsets.UTF_8);
            Files.writeString(OPENAPI_YAML, normalizedYaml, StandardCharsets.UTF_8);
        }

        // Snapshot drift assertion
        assertThat(Files.exists(OPENAPI_YAML))
                .as("Committed OpenAPI YAML snapshot must exist at %s (run with -Dunitmesh.export-openapi=true)", OPENAPI_YAML)
                .isTrue();
        String committedYaml = Files.readString(OPENAPI_YAML, StandardCharsets.UTF_8);
        assertThat(normalizedYaml)
                .as("Runtime OpenAPI YAML drifted from committed docs/openapi/openapi.yaml; re-export with -Dunitmesh.export-openapi=true")
                .isEqualTo(committedYaml);
    }
}
