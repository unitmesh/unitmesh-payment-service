package io.unitmesh.payment.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AccountDtos {

    private AccountDtos() {}

    public record CreateAccountRequest(
            @NotBlank String currencyCode,
            @Size(max = 128) String accountName
    ) {}

    public record InternalCreateProjectAccountRequest(
            @NotBlank String projectId,
            @NotBlank String ownerUserId,
            @NotBlank String currencyCode,
            @Size(max = 128) String accountName
    ) {}

    public record AccountResponse(
            String id,
            String accountNumber,
            String ownerUserId,
            String projectId,
            String currencyId,
            String currencyCode,
            String currencySymbol,
            int decimalPlaces,
            String accountType,
            String accountName,
            String status,
            String availableBalance,
            long balanceVersion,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
