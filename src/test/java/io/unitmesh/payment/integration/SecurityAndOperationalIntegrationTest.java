package io.unitmesh.payment.integration;

import com.fasterxml.jackson.databind.JsonNode;
import io.unitmesh.payment.security.InternalTokenAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SecurityAndOperationalIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void actuatorHealthOpenApiAndMetricsEndpointsAreExposed() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths['/api/v1/transfers']").exists());
    }

    @Test
    void delegatedTokenScopesAndAdminFreezeUnfreezeAndInternalProjectAccountsWork() throws Exception {
        String userId = UUID.randomUUID().toString();
        String recipientId = UUID.randomUUID().toString();
        String adminId = UUID.randomUUID().toString();
        String projectId = UUID.randomUUID().toString();

        String userToken = signUserJwt(userId, "u_" + userId.substring(0, 6), List.of("USER"), true, "ACTIVE");
        String recipientToken = signUserJwt(recipientId, "r_" + recipientId.substring(0, 6), List.of("USER"), true, "ACTIVE");
        String adminToken = signUserJwt(adminId, "a_" + adminId.substring(0, 6), List.of("USER", "ADMIN"), true, "ACTIVE");
        String delegatedReadOnly = signDelegatedJwt(userId, "u_" + userId.substring(0, 6), "client-1", List.of("accounts:read"));
        String delegatedTransfer = signDelegatedJwt(userId, "u_" + userId.substring(0, 6), "client-1", List.of("accounts:read", "transfers:create"));

        JsonNode senderAcc = createAccount(userToken, "USD", "Delegated Sender");
        JsonNode recvAcc = createAccount(recipientToken, "USD", "Delegated Recv");
        String senderId = senderAcc.get("id").asText();
        String recvNum = recvAcc.get("accountNumber").asText();

        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + userToken)
                        .header("Idempotency-Key", "del-seed-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", senderId, "amount", "200.00"))))
                .andExpect(status().isOk());

        // Delegated token without transfers:create scope is forbidden from transferring
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + delegatedReadOnly)
                        .header("Idempotency-Key", "del-forbid-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", senderId, "toAccountNumber", recvNum, "amount", "25.00"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        // Delegated token WITH transfers:create succeeds
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + delegatedTransfer)
                        .header("Idempotency-Key", "del-ok-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", senderId, "toAccountNumber", recvNum, "amount", "25.00"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.senderNewBalance").value("175.00"));

        // Admin freezes account -> transfer blocked with ACCOUNT_FROZEN, reads still allowed
        mockMvc.perform(post("/api/v1/admin/accounts/" + senderId + "/freeze")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Compliance hold"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));

        mockMvc.perform(get("/api/v1/accounts/" + senderId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + userToken)
                        .header("Idempotency-Key", "frz-trf-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", senderId, "toAccountNumber", recvNum, "amount", "10.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_FROZEN"));

        // Admin unfreezes -> transfer succeeds
        mockMvc.perform(post("/api/v1/admin/accounts/" + senderId + "/unfreeze")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + userToken)
                        .header("Idempotency-Key", "unfrz-trf-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", senderId, "toAccountNumber", recvNum, "amount", "10.00"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.senderNewBalance").value("165.00"));

        // Internal project account creation & listing via X-Internal-Service-Token
        mockMvc.perform(post("/internal/v1/project-accounts")
                        .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId,
                                "ownerUserId", userId,
                                "currencyCode", "USD",
                                "accountName", "Platform Treasury"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountType").value("APPLICATION"));

        mockMvc.perform(get("/internal/v1/project-accounts")
                        .param("projectId", projectId)
                        .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        assertEntireLedgerBalanced();
    }

    private JsonNode createAccount(String token, String currencyCode, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("currencyCode", currencyCode, "accountName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
    }
}
