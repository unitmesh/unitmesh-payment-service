package io.unitmesh.payment.ledger;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public record PostingCommand(
        TransactionType transactionType,
        String principalType,
        String principalId,
        String endpoint,
        String idempotencyKey,
        String requestHash,
        String initiatorUserId,
        String initiatorProjectId,
        String primaryCurrencyId,
        String description,
        Map<String, Object> metadata,
        String originalTransactionId,
        String sourceCurrencyId,
        String targetCurrencyId,
        BigDecimal sourceAmount,
        BigDecimal targetAmount,
        BigDecimal exchangeRate,
        Integer rateVersion,
        String roundingMethod,
        List<PostingLine> lines,
        Runnable underLockValidator,
        List<OutboxEventSpec> outboxEvents,
        Function<PostingOutcome, Object> responseBuilder
) {
    public record OutboxEventSpec(
            String aggregateType,
            String eventType,
            Function<PostingOutcome, Map<String, Object>> payloadBuilder
    ) {}

    public record PostingOutcome(
            LedgerTransaction transaction,
            List<LedgerEntry> entries,
            Map<String, BigDecimal> postBalancesByAccountId
    ) {}
}
