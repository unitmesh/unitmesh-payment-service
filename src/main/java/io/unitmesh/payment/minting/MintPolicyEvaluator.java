package io.unitmesh.payment.minting;

import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

/**
 * Pure, deterministic minting policy evaluation engine supporting:
 * UNLIMITED, PER_TRANSACTION, DAILY, MONTHLY, PER_USER, PER_CURRENCY.
 */
@Component
public class MintPolicyEvaluator {

    public record UsageSnapshot(
            BigDecimal dailyUsed,
            BigDecimal monthlyUsed,
            BigDecimal perUserUsed,
            BigDecimal perCurrencyUsed
    ) {}

    public record EffectiveLimit(
            String policyId,
            PolicyScope scope,
            MintLimitType limitType,
            BigDecimal limitAmount,
            BigDecimal usedAmount,
            BigDecimal remainingAmount
    ) {}

    public List<EffectiveLimit> resolveEffectiveLimits(List<MintingPolicy> applicablePolicies, UsageSnapshot usage) {
        if (applicablePolicies == null || applicablePolicies.isEmpty()) {
            return List.of();
        }

        // Check if an explicit UNLIMITED policy exists at the highest matching scope
        int maxUnlimitedRank = -1;
        MintingPolicy unlimitedWinner = null;
        for (MintingPolicy p : applicablePolicies) {
            if (p.getStatus() == PolicyStatus.ACTIVE && p.getLimitType() == MintLimitType.UNLIMITED) {
                int rank = scopeRank(p);
                if (rank > maxUnlimitedRank) {
                    maxUnlimitedRank = rank;
                    unlimitedWinner = p;
                }
            }
        }

        // Resolve most-specific policy per limitType
        Map<MintLimitType, MintingPolicy> bestByType = new EnumMap<>(MintLimitType.class);
        for (MintingPolicy p : applicablePolicies) {
            if (p.getStatus() != PolicyStatus.ACTIVE || p.getLimitType() == MintLimitType.UNLIMITED) {
                continue;
            }
            if (unlimitedWinner != null && scopeRank(p) <= maxUnlimitedRank) {
                // Overridden by explicit UNLIMITED at same or higher specificity
                continue;
            }
            MintingPolicy existing = bestByType.get(p.getLimitType());
            if (existing == null || scopeRank(p) > scopeRank(existing)
                    || (scopeRank(p) == scopeRank(existing)
                        && p.getLimitAmount() != null && existing.getLimitAmount() != null
                        && p.getLimitAmount().compareTo(existing.getLimitAmount()) < 0)) {
                bestByType.put(p.getLimitType(), p);
            }
        }

        if (unlimitedWinner != null && bestByType.isEmpty()) {
            return List.of(new EffectiveLimit(
                    unlimitedWinner.getId(),
                    unlimitedWinner.getScope(),
                    MintLimitType.UNLIMITED,
                    null,
                    BigDecimal.ZERO,
                    null
            ));
        }

        List<EffectiveLimit> result = new ArrayList<>();
        for (MintingPolicy p : bestByType.values()) {
            BigDecimal used = usedFor(p.getLimitType(), usage);
            BigDecimal remaining = p.getLimitType() == MintLimitType.PER_TRANSACTION
                    ? p.getLimitAmount()
                    : p.getLimitAmount().subtract(used).max(BigDecimal.ZERO);
            result.add(new EffectiveLimit(
                    p.getId(),
                    p.getScope(),
                    p.getLimitType(),
                    p.getLimitAmount(),
                    used,
                    remaining
            ));
        }
        return result;
    }

    public void evaluateOrThrow(List<MintingPolicy> applicablePolicies, UsageSnapshot usage, BigDecimal requestedAmount, int decimalPlaces) {
        List<EffectiveLimit> limits = resolveEffectiveLimits(applicablePolicies, usage);
        for (EffectiveLimit limit : limits) {
            if (limit.limitType() == MintLimitType.UNLIMITED) {
                continue;
            }
            boolean violated;
            if (limit.limitType() == MintLimitType.PER_TRANSACTION) {
                violated = requestedAmount.compareTo(limit.limitAmount()) > 0;
            } else {
                violated = limit.usedAmount().add(requestedAmount).compareTo(limit.limitAmount()) > 0;
            }
            if (violated) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("policyId", limit.policyId());
                details.put("scope", limit.scope().name());
                details.put("limitType", limit.limitType().name());
                details.put("limitAmount", MoneyUtils.format(limit.limitAmount(), decimalPlaces));
                details.put("usedAmount", MoneyUtils.format(limit.usedAmount(), decimalPlaces));
                details.put("remainingAmount", MoneyUtils.format(limit.remainingAmount(), decimalPlaces));
                details.put("requestedAmount", MoneyUtils.format(requestedAmount, decimalPlaces));
                throw new UnitMeshException(
                        ErrorCode.MINT_LIMIT_EXCEEDED,
                        "Mint amount exceeds " + limit.limitType().name() + " limit of " + MoneyUtils.format(limit.limitAmount(), decimalPlaces),
                        details
                );
            }
        }
    }

    private BigDecimal usedFor(MintLimitType type, UsageSnapshot usage) {
        return switch (type) {
            case DAILY -> nonNull(usage.dailyUsed());
            case MONTHLY -> nonNull(usage.monthlyUsed());
            case PER_USER -> nonNull(usage.perUserUsed());
            case PER_CURRENCY -> nonNull(usage.perCurrencyUsed());
            case PER_TRANSACTION, UNLIMITED -> BigDecimal.ZERO;
        };
    }

    private BigDecimal nonNull(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO;
    }

    private int scopeRank(MintingPolicy p) {
        return switch (p.getScope()) {
            case PLATFORM -> 1;
            case CURRENCY -> 2;
            case USER -> p.getCurrencyId() != null ? 4 : 3;
        };
    }
}
