package io.unitmesh.payment.integration;

import com.fasterxml.jackson.databind.JsonNode;
import io.unitmesh.payment.account.AccountBalance;
import io.unitmesh.payment.account.AccountBalanceRepository;
import io.unitmesh.payment.account.AccountNumberGenerator;
import io.unitmesh.payment.security.InternalTokenAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PaymentFlowIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AccountBalanceRepository accountBalanceRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void fullEndToEndPaymentFlowsAndLedgerIntegrity() throws Exception {
        String aliceId = UUID.randomUUID().toString();
        String bobId = UUID.randomUUID().toString();
        String adminId = UUID.randomUUID().toString();
        String unverifiedId = UUID.randomUUID().toString();
        String projectId = UUID.randomUUID().toString();

        String aliceToken = signUserJwt(aliceId, "alice_" + aliceId.substring(0, 6), List.of("USER"), true, "ACTIVE");
        String bobUsername = "bob_" + bobId.substring(0, 6);
        String bobToken = signUserJwt(bobId, bobUsername, List.of("USER"), true, "ACTIVE");
        String adminToken = signUserJwt(adminId, "admin_" + adminId.substring(0, 6), List.of("USER", "ADMIN"), true, "ACTIVE");
        String unverifiedToken = signUserJwt(unverifiedId, "unver_" + unverifiedId.substring(0, 6), List.of("USER"), false, "PENDING_VERIFICATION");
        String projectToken = signProjectJwt(projectId, aliceId, List.of("accounts:create", "accounts:read", "balances:read", "transfers:create", "transactions:read"));

        // 0. Reject raw API keys directly
        mockMvc.perform(get("/api/v1/accounts")
                        .header("X-API-Key", "um_live_raw_secret_should_be_rejected"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 1. Seeded 100% virtual currencies exist (HTS base, UMC, UMX, UMP, UMT) & X-Request-Id echoed
        mockMvc.perform(get("/api/v1/currencies")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("X-Request-Id", "req-test-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-test-123"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.meta.requestId").value("req-test-123"))
                .andExpect(jsonPath("$.data.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(5)));

        // 2. Push user statuses via internal event endpoint (idempotent!)
        String statusEventId = UUID.randomUUID().toString();
        Map<String, Object> bobEvent = Map.of(
                "eventId", statusEventId,
                "eventType", "identity.user.status_changed",
                "producer", "unitmesh-identity-service",
                "aggregateId", bobId,
                "payload", Map.of("userId", bobId, "username", bobUsername, "displayName", "Bob Builder", "status", "ACTIVE", "emailVerified", true)
        );
        mockMvc.perform(post("/internal/v1/events/identity.user.status_changed")
                        .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(bobEvent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PROCESSED"));
        // Duplicate event ignored idempotently
        mockMvc.perform(post("/internal/v1/events/identity.user.status_changed")
                        .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(bobEvent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DUPLICATE_IGNORED"));

        // 3. Account creation (valid Luhn account number) & unauthorized access returns 404
        JsonNode aliceHts = createAccount(aliceToken, "HTS", "Alice Main HTS");
        String aliceHtsId = aliceHts.get("id").asText();
        String aliceHtsNumber = aliceHts.get("accountNumber").asText();
        assertThat(AccountNumberGenerator.isValid(aliceHtsNumber)).isTrue();
        assertThat(aliceHts.get("availableBalance").asText()).isEqualTo("0.00");

        // Bob cannot view Alice's account -> 404 ACCOUNT_NOT_FOUND (no existence leak)
        mockMvc.perform(get("/api/v1/accounts/" + aliceHtsId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_FOUND"));

        // Unverified user cannot create account -> EMAIL_NOT_VERIFIED
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + unverifiedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("currencyCode", "HTS", "accountName", "Blocked"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));

        // 4. Minting validations: missing Idempotency-Key, excess precision, limit exceeded, success + idempotency replay & conflict
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "100.00"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "mint-prec-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "10.005"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_AMOUNT_PRECISION"));

        // Exceeds seeded default PER_TRANSACTION limit of 100000
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "mint-limit-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "200000.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("MINT_LIMIT_EXCEEDED"));

        // Valid mint of 1000.00 HTS
        String mintKey = "mint-ok-" + UUID.randomUUID();
        MvcResult mintRes1 = mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", mintKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "1000.00", "description", "Initial virtual seed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBalance").value("1000.00"))
                .andReturn();
        String mintRef = objectMapper.readTree(mintRes1.getResponse().getContentAsString()).path("data").path("reference").asText();

        // Same key + same payload -> exact replay, balance unchanged
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", mintKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "1000.00", "description", "Initial virtual seed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reference").value(mintRef))
                .andExpect(jsonPath("$.data.newBalance").value("1000.00"));

        // Same key + DIFFERENT payload -> 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", mintKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceHtsId, "amount", "500.00", "description", "Different"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

        // 5. Base currency lock: now that a ledger transaction exists, changing base currency returns 409 BASE_CURRENCY_LOCKED
        String umcCurrencyId = "10000000-0000-4000-8000-000000000002";
        mockMvc.perform(patch("/api/v1/admin/currencies/" + umcCurrencyId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("baseCurrency", true))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("BASE_CURRENCY_LOCKED"));

        // 6. Transfers: same-account, currency mismatch, ambiguous recipient, username transfer, insufficient balance
        JsonNode bobHts1 = createAccount(bobToken, "HTS", "Bob Primary HTS");
        String bobHts1Num = bobHts1.get("accountNumber").asText();
        JsonNode bobHts2 = createAccount(bobToken, "HTS", "Bob Reserve HTS");
        JsonNode bobUmc = createAccount(bobToken, "UMC", "Bob UMC");

        // Same account transfer rejected
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "trf-same-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toAccountNumber", aliceHtsNumber, "amount", "10.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("SAME_ACCOUNT_TRANSFER"));

        // Currency mismatch rejected
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "trf-ccy-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toAccountNumber", bobUmc.get("accountNumber").asText(), "amount", "10.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("CURRENCY_MISMATCH"));

        // Ambiguous recipient by username when Bob owns 2 active HTS accounts -> returns 422 AMBIGUOUS_RECIPIENT with public options ONLY
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "trf-ambig-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toUsername", bobUsername, "amount", "50.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("AMBIGUOUS_RECIPIENT"))
                .andExpect(jsonPath("$.error.details.options.length()").value(2))
                .andExpect(jsonPath("$.error.details.options[0].accountNumber").exists())
                .andExpect(jsonPath("$.error.details.options[0].email").doesNotExist());

        // Close Bob's second HTS account (zero balance succeeds)
        mockMvc.perform(post("/api/v1/accounts/" + bobHts2.get("id").asText() + "/close")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));

        // Now transfer by username succeeds unambiguously!
        MvcResult trfRes = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "trf-bob-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fromAccountId", aliceHtsId,
                                "toUsername", bobUsername,
                                "amount", "250.00",
                                "description", "Invoice #42"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.senderNewBalance").value("750.00"))
                .andExpect(jsonPath("$.data.toAccountNumber").value(bobHts1Num))
                .andReturn();
        String trfTxId = objectMapper.readTree(trfRes.getResponse().getContentAsString()).path("data").path("transactionId").asText();
        String trfRef = objectMapper.readTree(trfRes.getResponse().getContentAsString()).path("data").path("reference").asText();

        // Closing account with non-zero balance rejected
        mockMvc.perform(post("/api/v1/accounts/" + bobHts1.get("id").asText() + "/close")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NON_ZERO_BALANCE"));

        // Insufficient balance rejected
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "trf-insuff-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fromAccountId", aliceHtsId,
                                "toAccountNumber", bobHts1Num,
                                "amount", "900.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_BALANCE"));

        // 7. 4-entry FX Conversion: Alice converts 100.00 HTS -> UMC (1 HTS = 0.100000 UMC) and then UMC -> UMP (via base HTS!)
        JsonNode aliceUmc = createAccount(aliceToken, "UMC", "Alice UMC");
        JsonNode aliceUmp = createAccount(aliceToken, "UMP", "Alice UMP");
        String aliceUmcId = aliceUmc.get("id").asText();
        String aliceUmpId = aliceUmp.get("id").asText();

        mockMvc.perform(post("/api/v1/conversions/quote")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toAccountId", aliceUmcId, "amount", "100.00"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roundingMethod").value("HALF_UP"))
                .andExpect(jsonPath("$.data.targetAmount").value("10.000000"));

        MvcResult convRes = mockMvc.perform(post("/api/v1/conversions")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "conv-hts-umc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toAccountId", aliceUmcId, "amount", "100.00", "description", "FX to UMC"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceAmount").value("100.00"))
                .andExpect(jsonPath("$.data.targetAmount").value("10.000000"))
                .andExpect(jsonPath("$.data.sourceNewBalance").value("650.00"))
                .andExpect(jsonPath("$.data.targetNewBalance").value("10.000000"))
                .andReturn();
        String convTxId = objectMapper.readTree(convRes.getResponse().getContentAsString()).path("data").path("transactionId").asText();

        // Verify 4 entries created for CURRENCY_CONVERSION via Admin entries endpoint
        mockMvc.perform(get("/api/v1/admin/ledger/transactions/" + convTxId + "/entries")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries.length()").value(4));

        // Via-base conversion: UMC -> UMP (routes UMC -> HTS -> UMP with single final HALF_UP rounding to 0 dp)
        // 5.000000 UMC * 10.00 HTS/UMC * 100 UMP/HTS = 5000 UMP
        mockMvc.perform(post("/api/v1/conversions")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "conv-umc-ump-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceUmcId, "toAccountId", aliceUmpId, "amount", "5.000000"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.viaBase").value(true))
                .andExpect(jsonPath("$.data.targetAmount").value("5000"));

        // 8. Custom Currency + max_supply + versioned rate history + owner-only mint + burn
        String customCode = "ALICE_" + aliceId.substring(0, 4).toUpperCase();
        MvcResult ccRes = mockMvc.perform(post("/api/v1/currencies")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", customCode,
                                "name", "Alice Token",
                                "symbol", "ALC",
                                "decimalPlaces", 2,
                                "conversionRate", "2.00",
                                "maxSupply", "500.00",
                                "transfersEnabled", true))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currencyType").value("CUSTOM"))
                .andReturn();
        String customCcyId = objectMapper.readTree(ccRes.getResponse().getContentAsString()).path("data").path("id").asText();

        // Update custom currency rate -> version 2
        mockMvc.perform(patch("/api/v1/currencies/" + customCcyId)
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("conversionRate", "2.50"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rateToBase").value("2.5"));

        mockMvc.perform(get("/api/v1/currencies/" + customCode + "/rates/history")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        JsonNode aliceCustomAcc = createAccount(aliceToken, customCode, "Alice Treasury");
        JsonNode bobCustomAcc = createAccount(bobToken, customCode, "Bob ALC");

        // Bob cannot mint Alice's custom currency -> 403 FORBIDDEN
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + bobToken)
                        .header("Idempotency-Key", "mint-bob-alc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", bobCustomAcc.get("id").asText(), "amount", "10.00"))))
                .andExpect(status().isForbidden());

        // Alice mints 400.00, then tries 200.00 -> MAX_SUPPLY_EXCEEDED (max 500)
        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "mint-alc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceCustomAcc.get("id").asText(), "amount", "400.00"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "mint-alc-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceCustomAcc.get("id").asText(), "amount", "200.00"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("MAX_SUPPLY_EXCEEDED"));

        // Burn 150.00 ALC -> reduces net supply to 250.00, allowing another 200.00 mint!
        mockMvc.perform(post("/api/v1/burn")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "burn-alc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceCustomAcc.get("id").asText(), "amount", "150.00", "description", "Supply burn"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBalance").value("250.00"));

        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "mint-alc-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", aliceCustomAcc.get("id").asText(), "amount", "200.00"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBalance").value("450.00"));

        // 9. Admin Reversal & Adjustment with mandatory reason
        mockMvc.perform(post("/api/v1/admin/ledger/transactions/" + trfTxId + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "rev-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Dispute resolution"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactionType").value("REVERSAL"));

        // Double reversal rejected with 409 TRANSACTION_ALREADY_REVERSED
        mockMvc.perform(post("/api/v1/admin/ledger/transactions/" + trfTxId + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "rev-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Duplicate attempt"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("TRANSACTION_ALREADY_REVERSED"));

        // Admin Adjustment with reason
        mockMvc.perform(post("/api/v1/admin/ledger/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "adj-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", bobHts1.get("id").asText(),
                                "direction", "CREDIT",
                                "amount", "25.00",
                                "reason", "Goodwill credit"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactionType").value("ADJUSTMENT"));

        // 10. Transaction history filters & detail
        mockMvc.perform(get("/api/v1/transactions")
                        .header("Authorization", "Bearer " + aliceToken)
                        .param("currency", "HTS")
                        .param("type", "TRANSFER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        mockMvc.perform(get("/api/v1/transactions/" + trfRef)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reference").value(trfRef))
                .andExpect(jsonPath("$.data.direction").value("INCOMING"));

        // 11. Platform Project JWT creates APPLICATION account and executes transfer
        MvcResult appAccRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + projectToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("currencyCode", "HTS", "accountName", "Game Escrow"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountType").value("APPLICATION"))
                .andExpect(jsonPath("$.data.projectId").value(projectId))
                .andReturn();
        String appAccId = objectMapper.readTree(appAccRes.getResponse().getContentAsString()).path("data").path("id").asText();
        String appAccNumber = objectMapper.readTree(appAccRes.getResponse().getContentAsString()).path("data").path("accountNumber").asText();

        // Alice funds the project APPLICATION account, then Project transfers out using Project JWT!
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "fund-app-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", aliceHtsId, "toAccountNumber", appAccNumber, "amount", "50.00"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + projectToken)
                        .header("Idempotency-Key", "proj-payout-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fromAccountId", appAccId, "toAccountNumber", bobHts1Num, "amount", "20.00", "description", "Game reward"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.senderNewBalance").value("30.00"));

        // 12. Suspended user via Identity event immediately blocked on money mutations
        Map<String, Object> suspendEvent = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", "identity.user.status_changed",
                "producer", "unitmesh-identity-service",
                "aggregateId", bobId,
                "payload", Map.of("userId", bobId, "username", bobUsername, "status", "SUSPENDED", "emailVerified", true)
        );
        mockMvc.perform(post("/internal/v1/events/identity.user.status_changed")
                        .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(suspendEvent)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/mint")
                        .header("Authorization", "Bearer " + bobToken)
                        .header("Idempotency-Key", "mint-suspended-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", bobHts1.get("id").asText(), "amount", "10.00"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_OWNER_SUSPENDED"));

        // 13. Projection Drift Detection (dry-run detects tampered balance; explicit repair fixes it)
        jdbcTemplate.update("UPDATE account_balances SET available_balance = 9999.00 WHERE account_id = ?", aliceHtsId);

        mockMvc.perform(post("/api/v1/admin/ledger/rebuild-projections")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("repair", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.driftedAccountsCount").value(1))
                .andExpect(jsonPath("$.data.repairedAccountsCount").value(0));

        // Verify dry-run did NOT mutate the DB
        AccountBalance stillDrifted = accountBalanceRepository.findById(aliceHtsId).orElseThrow();
        assertThat(stillDrifted.getAvailableBalance()).isEqualByComparingTo("9999.00");

        // Now run with repair=true + mandatory reason
        mockMvc.perform(post("/api/v1/admin/ledger/rebuild-projections")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("repair", true, "reason", "Test drift repair"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.driftedAccountsCount").value(1))
                .andExpect(jsonPath("$.data.repairedAccountsCount").value(1))
                .andExpect(jsonPath("$.data.unbalancedTransactionsCount").value(0));

        AccountBalance repaired = accountBalanceRepository.findById(aliceHtsId).orElseThrow();
        assertThat(repaired.getAvailableBalance()).isEqualByComparingTo("850.00"); // 1000 - 250 - 100 + 250(rev) - 50 = 850.00

        // 14. Admin Stats & Audit Logs endpoints work
        mockMvc.perform(get("/api/v1/admin/stats")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTransactions").value(org.hamcrest.Matchers.greaterThan(0)));

        mockMvc.perform(get("/api/v1/admin/payment/audit-logs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(org.hamcrest.Matchers.greaterThan(0)));

        // Final invariant assertion across entire DB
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
