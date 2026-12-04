package io.unitmesh.payment.transaction;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

public final class TransactionDtos {

    private TransactionDtos() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CounterpartyInfo(
            String type,          // USER_ACCOUNT or SYSTEM_ACCOUNT
            String accountNumber,
            String accountName,
            String username,
            String displayName,
            String systemAccountType
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TransactionResponse(
            String id,
            String reference,
            String type,
            String status,
            String direction,     // INCOMING, OUTGOING, SELF
            String currency,
            String amount,
            CounterpartyInfo sender,
            CounterpartyInfo receiver,
            String description,
            String originalTransactionId,
            String sourceCurrency,
            String targetCurrency,
            String sourceAmount,
            String targetAmount,
            String exchangeRate,
            Integer rateVersion,
            String roundingMethod,
            Instant createdAt,
            Instant postedAt
    ) {}

    public record LedgerEntryResponse(
            String id,
            String transactionId,
            String ledgerAccountId,
            String accountId,
            String accountNumber,
            String systemAccountType,
            String currency,
            String entryType,
            String amount,
            Instant createdAt
    ) {}

    public record TransactionWithEntriesResponse(
            TransactionResponse transaction,
            List<LedgerEntryResponse> entries
    ) {}
}
