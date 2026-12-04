package io.unitmesh.payment.minting;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class MintDtos {

    private MintDtos() {}

    public record MintRequest(
            @NotBlank String accountId,
            @NotBlank String amount,
            @Size(max = 512) String description
    ) {}

    public record MintResponse(
            String transactionId,
            String reference,
            String accountId,
            String accountNumber,
            String currency,
            String amount,
            String newBalance,
            String status,
            Instant postedAt
    ) {}

    public record MintLimitItem(
            String policyId,
            String scope,
            String limitType,
            String limitAmount,
            String usedAmount,
            String remainingAmount
    ) {}

    public record MintLimitsResponse(
            String accountId,
            String currency,
            String maxSupply,
            String currentNetSupply,
            String remainingSupply,
            List<MintLimitItem> limits
    ) {}

    public record MintingPolicyResponse(
            String id,
            String currencyId,
            String currencyCode,
            String userId,
            String scope,
            String limitType,
            String limitAmount,
            Long windowSeconds,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record CreateMintingPolicyRequest(
            String currencyCode,
            String userId,
            @NotBlank String scope,
            @NotBlank String limitType,
            String limitAmount,
            Long windowSeconds
    ) {}

    public record UpdateMintingPolicyRequest(
            String limitAmount,
            Long windowSeconds,
            String status
    ) {}
}
