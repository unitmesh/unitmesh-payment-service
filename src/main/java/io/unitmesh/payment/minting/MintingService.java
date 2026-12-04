package io.unitmesh.payment.minting;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.currency.CurrencyService;
import io.unitmesh.payment.currency.CurrencyStatus;
import io.unitmesh.payment.currency.CurrencyType;
import io.unitmesh.payment.ledger.*;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class MintingService {

    private final AccountService accountService;
    private final CurrencyRepository currencyRepository;
    private final CurrencyService currencyService;
    private final MintingPolicyRepository policyRepository;
    private final MintPolicyEvaluator policyEvaluator;
    private final LedgerTransactionRepository transactionRepository;
    private final LedgerPostingService postingService;
    private final IdempotencyService idempotencyService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public MintingService(
            AccountService accountService,
            CurrencyRepository currencyRepository,
            CurrencyService currencyService,
            MintingPolicyRepository policyRepository,
            MintPolicyEvaluator policyEvaluator,
            LedgerTransactionRepository transactionRepository,
            LedgerPostingService postingService,
            IdempotencyService idempotencyService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.accountService = accountService;
        this.currencyRepository = currencyRepository;
        this.currencyService = currencyService;
        this.policyRepository = policyRepository;
        this.policyEvaluator = policyEvaluator;
        this.transactionRepository = transactionRepository;
        this.postingService = postingService;
        this.idempotencyService = idempotencyService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    public MintDtos.MintResponse mint(UnitMeshPrincipal principal, MintDtos.MintRequest req, String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);
        if (principal.isProject()) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Project tokens cannot mint virtual currency");
        }

        Account account = accountService.requireOwnedOrProjectAccount(principal, req.accountId());
        accountService.assertAccountActive(account);

        Currency currency = currencyRepository.findById(account.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));
        if (currency.getStatus() != CurrencyStatus.ACTIVE) {
            throw new UnitMeshException(ErrorCode.CURRENCY_INACTIVE, "Cannot mint inactive currency: " + currency.getCode());
        }
        if (currency.getCurrencyType() == CurrencyType.CUSTOM
                && !principal.userId().equals(currency.getOwnerUserId())) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Only the owner of a custom currency may mint it");
        }

        BigDecimal amount = MoneyUtils.parseAndValidatePositive(req.amount(), currency.getDecimalPlaces(), currency.getCode());
        String requestHash = idempotencyService.hashPayload(req);

        Runnable underLockValidator = () -> {
            // Re-evaluate minting policy limits in UTC under lock
            List<MintingPolicy> policies = policyRepository.findApplicableActivePolicies(principal.userId(), currency.getId());
            MintPolicyEvaluator.UsageSnapshot usage = computeUsageSnapshot(principal.userId(), currency.getId());
            policyEvaluator.evaluateOrThrow(policies, usage, amount, currency.getDecimalPlaces());

            // Check custom currency max_supply if configured
            if (currency.getMaxSupply() != null) {
                BigDecimal netIssued = transactionRepository.computeNetIssuedSupply(currency.getId());
                if (netIssued.add(amount).compareTo(currency.getMaxSupply()) > 0) {
                    BigDecimal remaining = currency.getMaxSupply().subtract(netIssued).max(BigDecimal.ZERO);
                    throw new UnitMeshException(
                            ErrorCode.MAX_SUPPLY_EXCEEDED,
                            "Minting " + MoneyUtils.format(amount, currency.getDecimalPlaces()) + " " + currency.getCode()
                                    + " would exceed max supply of " + MoneyUtils.format(currency.getMaxSupply(), currency.getDecimalPlaces()),
                            Map.of(
                                    "currency", currency.getCode(),
                                    "maxSupply", MoneyUtils.format(currency.getMaxSupply(), currency.getDecimalPlaces()),
                                    "currentSupply", MoneyUtils.format(netIssued, currency.getDecimalPlaces()),
                                    "remainingSupply", MoneyUtils.format(remaining, currency.getDecimalPlaces())
                            )
                    );
                }
            }
        };

        List<PostingLine> lines = List.of(
                PostingLine.systemDebit(SystemAccountType.ISSUANCE, currency.getId(), amount),
                PostingLine.userCredit(account.getId(), currency.getId(), amount)
        );

        PostingCommand.OutboxEventSpec outboxSpec = new PostingCommand.OutboxEventSpec(
                "TRANSACTION",
                "balance.minted",
                outcome -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("transactionId", outcome.transaction().getId());
                    p.put("reference", outcome.transaction().getReference());
                    p.put("accountId", account.getId());
                    p.put("accountNumber", account.getAccountNumber());
                    p.put("ownerUserId", account.getOwnerUserId());
                    p.put("projectId", account.getProjectId());
                    p.put("currency", currency.getCode());
                    p.put("amount", MoneyUtils.format(amount, currency.getDecimalPlaces()));
                    p.put("newBalance", MoneyUtils.format(outcome.postBalancesByAccountId().get(account.getId()), currency.getDecimalPlaces()));
                    p.put("postedAt", outcome.transaction().getPostedAt().toString());
                    return p;
                }
        );

        PostingCommand command = new PostingCommand(
                TransactionType.MINT,
                principal.principalType(),
                principal.principalId(),
                "POST:/api/v1/mint",
                idempotencyKey,
                requestHash,
                principal.userId(),
                null,
                currency.getId(),
                req.description(),
                Map.of("accountNumber", account.getAccountNumber()),
                null,
                null, null, null, null, null, null, null,
                lines,
                underLockValidator,
                List.of(outboxSpec),
                outcome -> new MintDtos.MintResponse(
                        outcome.transaction().getId(),
                        outcome.transaction().getReference(),
                        account.getId(),
                        account.getAccountNumber(),
                        currency.getCode(),
                        MoneyUtils.format(amount, currency.getDecimalPlaces()),
                        MoneyUtils.format(outcome.postBalancesByAccountId().get(account.getId()), currency.getDecimalPlaces()),
                        outcome.transaction().getStatus().name(),
                        outcome.transaction().getPostedAt()
                )
        );

        MintDtos.MintResponse response = postingService.post(command, MintDtos.MintResponse.class);

        auditService.record("USER", principal.userId(), "BALANCE_MINTED", "ACCOUNT", account.getId(),
                Map.of("reference", response.reference(), "currency", currency.getCode(), "amount", response.amount()));

        return response;
    }

    @Transactional(readOnly = true)
    public MintDtos.MintLimitsResponse getMintLimits(UnitMeshPrincipal principal, String accountId) {
        Account account = accountService.requireAccessibleAccount(principal, accountId, "accounts:read", "balances:read");
        Currency currency = currencyRepository.findById(account.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        String userId = principal.isProject() ? account.getOwnerUserId() : principal.userId();
        List<MintingPolicy> policies = policyRepository.findApplicableActivePolicies(userId, currency.getId());
        MintPolicyEvaluator.UsageSnapshot usage = computeUsageSnapshot(userId, currency.getId());
        List<MintPolicyEvaluator.EffectiveLimit> effective = policyEvaluator.resolveEffectiveLimits(policies, usage);

        int dp = currency.getDecimalPlaces();
        List<MintDtos.MintLimitItem> items = effective.stream()
                .map(el -> new MintDtos.MintLimitItem(
                        el.policyId(),
                        el.scope().name(),
                        el.limitType().name(),
                        el.limitAmount() != null ? MoneyUtils.format(el.limitAmount(), dp) : null,
                        MoneyUtils.format(el.usedAmount(), dp),
                        el.remainingAmount() != null ? MoneyUtils.format(el.remainingAmount(), dp) : null
                ))
                .toList();

        BigDecimal netSupply = transactionRepository.computeNetIssuedSupply(currency.getId());
        String maxSupplyStr = currency.getMaxSupply() != null ? MoneyUtils.format(currency.getMaxSupply(), dp) : null;
        String remainingSupplyStr = currency.getMaxSupply() != null
                ? MoneyUtils.format(currency.getMaxSupply().subtract(netSupply).max(BigDecimal.ZERO), dp)
                : null;

        return new MintDtos.MintLimitsResponse(
                account.getId(),
                currency.getCode(),
                maxSupplyStr,
                MoneyUtils.format(netSupply, dp),
                remainingSupplyStr,
                items
        );
    }

    @Transactional(readOnly = true)
    public List<MintDtos.MintingPolicyResponse> listAllPoliciesAdmin() {
        Map<String, Currency> currencies = new HashMap<>();
        currencyRepository.findAll().forEach(c -> currencies.put(c.getId(), c));
        return policyRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(p -> toPolicyResponse(p, p.getCurrencyId() != null ? currencies.get(p.getCurrencyId()) : null))
                .toList();
    }

    @Transactional
    public MintDtos.MintingPolicyResponse createPolicyAdmin(UnitMeshPrincipal admin, MintDtos.CreateMintingPolicyRequest req) {
        PolicyScope scope = parseScope(req.scope());
        MintLimitType limitType = parseLimitType(req.limitType());

        Currency currency = null;
        if (req.currencyCode() != null && !req.currencyCode().isBlank()) {
            currency = currencyService.findByCodeOrThrow(req.currencyCode());
        }
        if (scope == PolicyScope.CURRENCY && currency == null) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "currencyCode is required for CURRENCY scope policy");
        }
        if (scope == PolicyScope.USER && (req.userId() == null || req.userId().isBlank())) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "userId is required for USER scope policy");
        }

        BigDecimal limitAmount = null;
        if (limitType != MintLimitType.UNLIMITED) {
            limitAmount = MoneyUtils.toDbScale(MoneyUtils.parsePositiveDecimal(req.limitAmount(), "limitAmount"));
        }

        Long windowSec = req.windowSeconds();
        if (windowSec == null) {
            windowSec = switch (limitType) {
                case DAILY -> 86400L;
                case MONTHLY -> 2592000L;
                default -> null;
            };
        }

        Instant now = Instant.now();
        MintingPolicy policy = new MintingPolicy(
                UUID.randomUUID().toString(),
                currency != null ? currency.getId() : null,
                req.userId() != null && !req.userId().isBlank() ? req.userId().trim() : null,
                scope,
                limitType,
                limitAmount,
                windowSec,
                PolicyStatus.ACTIVE,
                now
        );
        policyRepository.save(policy);

        auditService.record("ADMIN", admin.userId(), "MINTING_POLICY_CREATED", "MINTING_POLICY", policy.getId(),
                Map.of("scope", scope.name(), "limitType", limitType.name(), "limitAmount", limitAmount != null ? limitAmount.toPlainString() : "UNLIMITED"));

        return toPolicyResponse(policy, currency);
    }

    @Transactional
    public MintDtos.MintingPolicyResponse updatePolicyAdmin(UnitMeshPrincipal admin, String policyId, MintDtos.UpdateMintingPolicyRequest req) {
        MintingPolicy policy = policyRepository.findById(policyId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Minting policy not found"));

        if (req.limitAmount() != null && !req.limitAmount().isBlank() && policy.getLimitType() != MintLimitType.UNLIMITED) {
            policy.setLimitAmount(MoneyUtils.toDbScale(MoneyUtils.parsePositiveDecimal(req.limitAmount(), "limitAmount")));
        }
        if (req.windowSeconds() != null) {
            policy.setWindowSeconds(req.windowSeconds());
        }
        if (req.status() != null && !req.status().isBlank()) {
            try {
                policy.setStatus(PolicyStatus.valueOf(req.status().trim().toUpperCase()));
            } catch (IllegalArgumentException ex) {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid policy status: " + req.status());
            }
        }
        policy.setUpdatedAt(Instant.now());
        policyRepository.save(policy);

        Currency currency = policy.getCurrencyId() != null
                ? currencyRepository.findById(policy.getCurrencyId()).orElse(null)
                : null;

        auditService.record("ADMIN", admin.userId(), "MINTING_POLICY_UPDATED", "MINTING_POLICY", policy.getId(),
                Map.of("status", policy.getStatus().name()));

        return toPolicyResponse(policy, currency);
    }

    private MintPolicyEvaluator.UsageSnapshot computeUsageSnapshot(String userId, String currencyId) {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        Instant startOfDayUtc = todayUtc.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant startOfMonthUtc = todayUtc.withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant epochStart = Instant.EPOCH;

        BigDecimal dailyUsed = transactionRepository.sumUserCurrencyMintedSince(userId, currencyId, startOfDayUtc);
        BigDecimal monthlyUsed = transactionRepository.sumUserCurrencyMintedSince(userId, currencyId, startOfMonthUtc);
        BigDecimal perUserUsed = transactionRepository.sumUserMintedSince(userId, epochStart);
        BigDecimal perCurrencyUsed = transactionRepository.sumCurrencyMintedSince(currencyId, epochStart);

        return new MintPolicyEvaluator.UsageSnapshot(dailyUsed, monthlyUsed, perUserUsed, perCurrencyUsed);
    }

    private PolicyScope parseScope(String raw) {
        try {
            return PolicyScope.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid policy scope: " + raw);
        }
    }

    private MintLimitType parseLimitType(String raw) {
        try {
            return MintLimitType.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid limit type: " + raw);
        }
    }

    private MintDtos.MintingPolicyResponse toPolicyResponse(MintingPolicy p, Currency c) {
        int dp = c != null ? c.getDecimalPlaces() : 2;
        return new MintDtos.MintingPolicyResponse(
                p.getId(),
                p.getCurrencyId(),
                c != null ? c.getCode() : null,
                p.getUserId(),
                p.getScope().name(),
                p.getLimitType().name(),
                p.getLimitAmount() != null ? MoneyUtils.format(p.getLimitAmount(), dp) : null,
                p.getWindowSeconds(),
                p.getStatus().name(),
                p.getCreatedAt(),
                p.getUpdatedAt()
        );
    }
}
