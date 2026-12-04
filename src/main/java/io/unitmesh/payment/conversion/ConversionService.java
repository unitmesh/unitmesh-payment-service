package io.unitmesh.payment.conversion;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.currency.CurrencyService;
import io.unitmesh.payment.currency.CurrencyStatus;
import io.unitmesh.payment.currency.ExchangeRateResolution;
import io.unitmesh.payment.currency.ExchangeRateService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConversionService {

    public static final String ROUNDING_METHOD = "HALF_UP";

    private final AccountService accountService;
    private final CurrencyRepository currencyRepository;
    private final CurrencyService currencyService;
    private final ExchangeRateService exchangeRateService;
    private final LedgerPostingService postingService;
    private final IdempotencyService idempotencyService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public ConversionService(
            AccountService accountService,
            CurrencyRepository currencyRepository,
            CurrencyService currencyService,
            ExchangeRateService exchangeRateService,
            LedgerPostingService postingService,
            IdempotencyService idempotencyService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.accountService = accountService;
        this.currencyRepository = currencyRepository;
        this.currencyService = currencyService;
        this.exchangeRateService = exchangeRateService;
        this.postingService = postingService;
        this.idempotencyService = idempotencyService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    @Transactional(readOnly = true)
    public ConversionDtos.QuoteResponse quote(UnitMeshPrincipal principal, ConversionDtos.QuoteRequest req) {
        Currency sourceCurrency;
        Currency targetCurrency;

        if (req.fromAccountId() != null && !req.fromAccountId().isBlank()
                && req.toAccountId() != null && !req.toAccountId().isBlank()) {
            Account fromAcc = accountService.requireAccessibleAccount(principal, req.fromAccountId(), "accounts:read", "balances:read");
            Account toAcc = accountService.requireAccessibleAccount(principal, req.toAccountId(), "accounts:read", "balances:read");
            sourceCurrency = currencyRepository.findById(fromAcc.getCurrencyId())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Source currency not found"));
            targetCurrency = currencyRepository.findById(toAcc.getCurrencyId())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Target currency not found"));
        } else if (req.sourceCurrency() != null && !req.sourceCurrency().isBlank()
                && req.targetCurrency() != null && !req.targetCurrency().isBlank()) {
            sourceCurrency = currencyService.findByCodeOrThrow(req.sourceCurrency());
            targetCurrency = currencyService.findByCodeOrThrow(req.targetCurrency());
        } else {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Provide either fromAccountId/toAccountId or sourceCurrency/targetCurrency");
        }

        if (sourceCurrency.getId().equals(targetCurrency.getId())) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Source and target currencies must be different for conversion");
        }

        BigDecimal sourceAmount = MoneyUtils.parseAndValidatePositive(req.amount(), sourceCurrency.getDecimalPlaces(), sourceCurrency.getCode());
        Instant now = Instant.now();
        ExchangeRateResolution resolution = exchangeRateService.resolveRate(sourceCurrency, targetCurrency, now);
        BigDecimal targetAmount = computeTargetAmount(sourceAmount, resolution, targetCurrency.getDecimalPlaces());

        return new ConversionDtos.QuoteResponse(
                sourceCurrency.getCode(),
                targetCurrency.getCode(),
                MoneyUtils.format(sourceAmount, sourceCurrency.getDecimalPlaces()),
                MoneyUtils.format(targetAmount, targetCurrency.getDecimalPlaces()),
                MoneyUtils.formatRate(resolution.effectiveRate()),
                resolution.rateVersion(),
                resolution.viaBase(),
                ROUNDING_METHOD,
                now
        );
    }

    public ConversionDtos.ConversionResponse convert(UnitMeshPrincipal principal, ConversionDtos.ConversionRequest req, String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);

        if ((principal.isProject() || principal.isDelegated()) && !principal.hasScope("transfers:create")) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: transfers:create");
        }

        Account sourceAccount = accountService.requireOwnedOrProjectAccount(principal, req.fromAccountId());
        Account targetAccount = accountService.requireOwnedOrProjectAccount(principal, req.toAccountId());

        if (sourceAccount.getId().equals(targetAccount.getId())) {
            throw new UnitMeshException(ErrorCode.SAME_ACCOUNT_TRANSFER, "Source and target accounts cannot be the same");
        }
        accountService.assertAccountActive(sourceAccount);
        accountService.assertAccountActive(targetAccount);

        Currency sourceCurrency = currencyRepository.findById(sourceAccount.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Source currency not found"));
        Currency targetCurrency = currencyRepository.findById(targetAccount.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Target currency not found"));

        if (sourceCurrency.getId().equals(targetCurrency.getId())) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Cannot convert between accounts of the same currency; use transfer instead");
        }
        if (targetCurrency.getStatus() != CurrencyStatus.ACTIVE) {
            throw new UnitMeshException(ErrorCode.CURRENCY_INACTIVE, "Target currency is inactive: " + targetCurrency.getCode());
        }

        BigDecimal sourceAmount = MoneyUtils.parseAndValidatePositive(req.amount(), sourceCurrency.getDecimalPlaces(), sourceCurrency.getCode());
        Instant now = Instant.now();
        ExchangeRateResolution resolution = exchangeRateService.resolveRate(sourceCurrency, targetCurrency, now);
        BigDecimal targetAmount = computeTargetAmount(sourceAmount, resolution, targetCurrency.getDecimalPlaces());

        if (targetAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Converted target amount rounds to zero; increase source amount");
        }

        String requestHash = idempotencyService.hashPayload(req);

        // 4-entry CURRENCY_CONVERSION balancing per currency via FX_POSITION
        List<PostingLine> lines = List.of(
                PostingLine.userDebit(sourceAccount.getId(), sourceCurrency.getId(), sourceAmount),
                PostingLine.systemCredit(SystemAccountType.FX_POSITION, sourceCurrency.getId(), sourceAmount),
                PostingLine.systemDebit(SystemAccountType.FX_POSITION, targetCurrency.getId(), targetAmount),
                PostingLine.userCredit(targetAccount.getId(), targetCurrency.getId(), targetAmount)
        );

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("fromAccountNumber", sourceAccount.getAccountNumber());
        metadata.put("toAccountNumber", targetAccount.getAccountNumber());
        metadata.put("viaBase", resolution.viaBase());

        PostingCommand command = new PostingCommand(
                TransactionType.CURRENCY_CONVERSION,
                principal.principalType(),
                principal.principalId(),
                "POST:/api/v1/conversions",
                idempotencyKey,
                requestHash,
                principal.isProject() ? sourceAccount.getOwnerUserId() : principal.userId(),
                principal.projectId(),
                sourceCurrency.getId(),
                req.description(),
                metadata,
                null,
                sourceCurrency.getId(),
                targetCurrency.getId(),
                MoneyUtils.toDbScale(sourceAmount),
                MoneyUtils.toDbScale(targetAmount),
                MoneyUtils.toDbScale(resolution.effectiveRate()),
                resolution.rateVersion(),
                ROUNDING_METHOD,
                lines,
                null,
                List.of(),
                outcome -> new ConversionDtos.ConversionResponse(
                        outcome.transaction().getId(),
                        outcome.transaction().getReference(),
                        sourceAccount.getId(),
                        targetAccount.getId(),
                        sourceCurrency.getCode(),
                        targetCurrency.getCode(),
                        MoneyUtils.format(sourceAmount, sourceCurrency.getDecimalPlaces()),
                        MoneyUtils.format(targetAmount, targetCurrency.getDecimalPlaces()),
                        MoneyUtils.formatRate(resolution.effectiveRate()),
                        resolution.rateVersion(),
                        resolution.viaBase(),
                        ROUNDING_METHOD,
                        MoneyUtils.format(outcome.postBalancesByAccountId().get(sourceAccount.getId()), sourceCurrency.getDecimalPlaces()),
                        MoneyUtils.format(outcome.postBalancesByAccountId().get(targetAccount.getId()), targetCurrency.getDecimalPlaces()),
                        outcome.transaction().getStatus().name(),
                        outcome.transaction().getPostedAt()
                )
        );

        ConversionDtos.ConversionResponse response = postingService.post(command, ConversionDtos.ConversionResponse.class);

        auditService.record(principal.principalType(), principal.principalId(), "CURRENCY_CONVERTED", "ACCOUNT", sourceAccount.getId(),
                Map.of("reference", response.reference(), "sourceCurrency", sourceCurrency.getCode(),
                        "targetCurrency", targetCurrency.getCode(), "sourceAmount", response.sourceAmount(),
                        "targetAmount", response.targetAmount(), "rate", response.rate()));

        return response;
    }

    public static BigDecimal computeTargetAmount(BigDecimal sourceAmount, ExchangeRateResolution resolution, int targetDecimalPlaces) {
        if (resolution.viaBase() && resolution.leg1Rate() != null && resolution.leg2Rate() != null) {
            return MoneyUtils.convertViaBase(sourceAmount, resolution.leg1Rate(), resolution.leg2Rate(), targetDecimalPlaces);
        }
        return MoneyUtils.convertDirect(sourceAmount, resolution.effectiveRate(), targetDecimalPlaces);
    }
}
