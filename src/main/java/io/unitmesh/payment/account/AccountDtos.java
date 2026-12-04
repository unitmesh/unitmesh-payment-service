package io.unitmesh.payment.account;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AccountDtos {

    private AccountDtos() {}

    public record CreateAccountRequest(
            @NotBlank @Schema(example = "HTS", description = "Active UnitMesh virtual currency code (e.g. HTS, UMC, UMX, UMP, UMT)") String currencyCode,
            @Size(max = 128) @Schema(example = "Primary HTS Account") String accountName
    ) {}

    public record InternalCreateProjectAccountRequest(
            @NotBlank String projectId,
            @NotBlank String ownerUserId,
            @NotBlank @Schema(example = "HTS") String currencyCode,
            @Size(max = 128) @Schema(example = "Application HTS Treasury") String accountName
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
