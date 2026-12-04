package io.unitmesh.payment.currency;

import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.ledger.LedgerAccount;
import io.unitmesh.payment.ledger.LedgerAccountRepository;
import io.unitmesh.payment.ledger.LedgerTransactionRepository;
import io.unitmesh.payment.ledger.SystemAccountType;
import io.unitmesh.payment.outbox.OutboxService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class CurrencyService {

    private final CurrencyRepository currencyRepository;
    private final CurrencyRateVersionRepository rateVersionRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerTransactionRepository ledgerTransactionRepository;
    private final ExchangeRateService exchangeRateService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public CurrencyService(
            CurrencyRepository currencyRepository,
            CurrencyRateVersionRepository rateVersionRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerTransactionRepository ledgerTransactionRepository,
            ExchangeRateService exchangeRateService,
            OutboxService outboxService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.currencyRepository = currencyRepository;
        this.rateVersionRepository = rateVersionRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerTransactionRepository = ledgerTransactionRepository;
        this.exchangeRateService = exchangeRateService;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    @Transactional(readOnly = true)
    public List<CurrencyDtos.CurrencyResponse> listActiveCurrencies(String typeFilter) {
        List<Currency> list;
        if (typeFilter != null && !typeFilter.isBlank()) {
            CurrencyType type;
            try {
                type = CurrencyType.valueOf(typeFilter.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid currency type filter: " + typeFilter);
            }
            list = currencyRepository.findByStatusAndCurrencyTypeOrderByCodeAsc(CurrencyStatus.ACTIVE, type);
        } else {
            list = currencyRepository.findByStatusOrderByCodeAsc(CurrencyStatus.ACTIVE);
        }
        Instant now = Instant.now();
        return list.stream().map(c -> toResponse(c, now)).toList();
    }

    @Transactional(readOnly = true)
    public List<CurrencyDtos.CurrencyResponse> listAllCurrenciesAdmin() {
        Instant now = Instant.now();
        return currencyRepository.findAllByOrderByCodeAsc().stream().map(c -> toResponse(c, now)).toList();
    }

    @Transactional
    public CurrencyDtos.CurrencyResponse createCustomCurrency(UnitMeshPrincipal principal, CurrencyDtos.CreateCustomCurrencyRequest req) {
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);
        if (principal.isProject()) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Projects cannot create custom currencies");
        }

        String code = req.code().trim().toUpperCase();
        if (currencyRepository.existsByCodeIgnoreCase(code)) {
            throw new UnitMeshException(ErrorCode.CURRENCY_ALREADY_EXISTS, "Currency code already exists: " + code);
        }

        BigDecimal rateToBase = MoneyUtils.parsePositiveDecimal(req.conversionRate(), "conversionRate");
        BigDecimal maxSupply = null;
        if (req.maxSupply() != null && !req.maxSupply().isBlank()) {
            maxSupply = MoneyUtils.parseAndValidatePositive(req.maxSupply(), req.decimalPlaces(), code);
        }

        Instant now = Instant.now();
        Currency currency = new Currency(
                UUID.randomUUID().toString(),
                code,
                req.name().trim(),
                req.symbol().trim(),
                req.decimalPlaces(),
                CurrencyType.CUSTOM,
                principal.userId(),
                false,
                maxSupply != null ? MoneyUtils.toDbScale(maxSupply) : null,
                req.transfersEnabled() == null || req.transfersEnabled(),
                CurrencyStatus.ACTIVE,
                now
        );
        currencyRepository.saveAndFlush(currency);
        ensureSystemLedgerAccounts(currency, now);
        exchangeRateService.recordRateToBase(currency, rateToBase, principal.userId(), false);

        outboxService.enqueue("CURRENCY", currency.getId(), "currency.created", Map.of(
                "currencyId", currency.getId(),
                "code", currency.getCode(),
                "currencyType", currency.getCurrencyType().name(),
                "ownerUserId", principal.userId(),
                "decimalPlaces", currency.getDecimalPlaces(),
                "rateToBase", MoneyUtils.formatRate(rateToBase)
        ));

        auditService.record("USER", principal.userId(), "CUSTOM_CURRENCY_CREATED", "CURRENCY", currency.getId(),
                Map.of("code", code, "rateToBase", MoneyUtils.formatRate(rateToBase)));

        return toResponse(currency, now);
    }

    @Transactional
    public CurrencyDtos.CurrencyResponse updateCustomCurrency(UnitMeshPrincipal principal, String currencyId, CurrencyDtos.UpdateCustomCurrencyRequest req) {
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);
        Currency currency = currencyRepository.findById(currencyId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        if (currency.getCurrencyType() != CurrencyType.CUSTOM) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "System currencies can only be modified by administrators");
        }
        if (!principal.isAdmin() && !principal.userId().equals(currency.getOwnerUserId())) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Only the currency owner can update this custom currency");
        }

        Instant now = Instant.now();
        if (req.name() != null && !req.name().isBlank()) {
            currency.setName(req.name().trim());
        }
        if (req.symbol() != null && !req.symbol().isBlank()) {
            currency.setSymbol(req.symbol().trim());
        }
        if (req.transfersEnabled() != null) {
            currency.setTransfersEnabled(req.transfersEnabled());
        }
        if (req.maxSupply() != null && !req.maxSupply().isBlank()) {
            BigDecimal ms = MoneyUtils.parseAndValidatePositive(req.maxSupply(), currency.getDecimalPlaces(), currency.getCode());
            currency.setMaxSupply(MoneyUtils.toDbScale(ms));
        }
        if (req.status() != null && !req.status().isBlank()) {
            currency.setStatus(parseStatus(req.status()));
        }
        currency.setUpdatedAt(now);
        currencyRepository.save(currency);

        if (req.conversionRate() != null && !req.conversionRate().isBlank()) {
            BigDecimal newRate = MoneyUtils.parsePositiveDecimal(req.conversionRate(), "conversionRate");
            exchangeRateService.recordRateToBase(currency, newRate, principal.userId(), true);
        }

        auditService.record("USER", principal.userId(), "CUSTOM_CURRENCY_UPDATED", "CURRENCY", currency.getId(),
                Map.of("code", currency.getCode(), "status", currency.getStatus().name()));

        return toResponse(currency, Instant.now());
    }

    @Transactional
    public CurrencyDtos.CurrencyResponse adminCreateSystemCurrency(UnitMeshPrincipal admin, CurrencyDtos.AdminCreateCurrencyRequest req) {
        String code = req.code().trim().toUpperCase();
        if (currencyRepository.existsByCodeIgnoreCase(code)) {
            throw new UnitMeshException(ErrorCode.CURRENCY_ALREADY_EXISTS, "Currency code already exists: " + code);
        }

        boolean wantsBase = Boolean.TRUE.equals(req.baseCurrency());
        if (wantsBase) {
            assertBaseCurrencyNotLocked();
            currencyRepository.findByBaseCurrencyTrue().ifPresent(existingBase -> {
                existingBase.setBaseCurrency(false);
                existingBase.setUpdatedAt(Instant.now());
                currencyRepository.save(existingBase);
            });
        }

        Instant now = Instant.now();
        Currency currency = new Currency(
                UUID.randomUUID().toString(),
                code,
                req.name().trim(),
                req.symbol().trim(),
                req.decimalPlaces(),
                CurrencyType.SYSTEM,
                null,
                wantsBase,
                null,
                true,
                CurrencyStatus.ACTIVE,
                now
        );
        currencyRepository.saveAndFlush(currency);
        ensureSystemLedgerAccounts(currency, now);

        BigDecimal rateToBase = wantsBase
                ? BigDecimal.ONE
                : (req.rateToBase() != null && !req.rateToBase().isBlank()
                ? MoneyUtils.parsePositiveDecimal(req.rateToBase(), "rateToBase")
                : null);
        if (rateToBase != null) {
            exchangeRateService.recordRateToBase(currency, rateToBase, admin.userId(), false);
        }

        outboxService.enqueue("CURRENCY", currency.getId(), "currency.created", Map.of(
                "currencyId", currency.getId(),
                "code", currency.getCode(),
                "currencyType", "SYSTEM",
                "decimalPlaces", currency.getDecimalPlaces(),
                "baseCurrency", wantsBase
        ));

        auditService.record("ADMIN", admin.userId(), "SYSTEM_CURRENCY_CREATED", "CURRENCY", currency.getId(),
                Map.of("code", code, "baseCurrency", wantsBase));

        return toResponse(currency, now);
    }

    @Transactional
    public CurrencyDtos.CurrencyResponse adminUpdateCurrency(UnitMeshPrincipal admin, String currencyId, CurrencyDtos.AdminUpdateCurrencyRequest req) {
        Currency currency = currencyRepository.findById(currencyId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        Instant now = Instant.now();
        if (req.baseCurrency() != null && req.baseCurrency() != currency.isBaseCurrency()) {
            assertBaseCurrencyNotLocked();
            if (Boolean.TRUE.equals(req.baseCurrency())) {
                if (currency.getCurrencyType() != CurrencyType.SYSTEM) {
                    throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Only a SYSTEM currency can be set as the base currency");
                }
                currencyRepository.findByBaseCurrencyTrue().ifPresent(existingBase -> {
                    existingBase.setBaseCurrency(false);
                    existingBase.setUpdatedAt(now);
                    currencyRepository.save(existingBase);
                });
                currency.setBaseCurrency(true);
            } else {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Platform must have an active base currency; designate another currency as base instead");
            }
        }

        if (req.status() != null && !req.status().isBlank()) {
            CurrencyStatus nextStatus = parseStatus(req.status());
            if (currency.isBaseCurrency() && nextStatus == CurrencyStatus.INACTIVE) {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Cannot disable the active base currency");
            }
            currency.setStatus(nextStatus);
        }
        if (req.name() != null && !req.name().isBlank()) {
            currency.setName(req.name().trim());
        }
        if (req.symbol() != null && !req.symbol().isBlank()) {
            currency.setSymbol(req.symbol().trim());
        }
        if (req.decimalPlaces() != null && req.decimalPlaces() != currency.getDecimalPlaces()) {
            if (ledgerTransactionRepository.count() > 0) {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Cannot alter decimal_places after ledger transactions exist");
            }
            currency.setDecimalPlaces(req.decimalPlaces());
        }
        if (req.transfersEnabled() != null) {
            currency.setTransfersEnabled(req.transfersEnabled());
        }
        currency.setUpdatedAt(now);
        currencyRepository.save(currency);

        auditService.record("ADMIN", admin.userId(), "SYSTEM_CURRENCY_UPDATED", "CURRENCY", currency.getId(),
                Map.of("code", currency.getCode(), "status", currency.getStatus().name(), "baseCurrency", currency.isBaseCurrency()));

        return toResponse(currency, now);
    }

    @Transactional
    public CurrencyDtos.CurrencyRateResponse adminConfigureRate(UnitMeshPrincipal admin, CurrencyDtos.ConfigureRateRequest req) {
        Currency source = findByCodeOrThrow(req.sourceCurrency());
        Currency target = findByCodeOrThrow(req.targetCurrency());
        BigDecimal rate = MoneyUtils.parsePositiveDecimal(req.rate(), "rate");
        boolean setInverse = req.setInverse() == null || req.setInverse();

        CurrencyExchangeRate saved = exchangeRateService.configureDirectPairRate(source, target, rate, setInverse, admin.userId());

        auditService.record("ADMIN", admin.userId(), "EXCHANGE_RATE_CONFIGURED", "CURRENCY_RATE", saved.getId(),
                Map.of("source", source.getCode(), "target", target.getCode(), "rate", MoneyUtils.formatRate(rate), "version", saved.getRateVersion()));

        return new CurrencyDtos.CurrencyRateResponse(
                source.getCode(),
                target.getCode(),
                MoneyUtils.formatRate(saved.getRate()),
                saved.getRateVersion(),
                false,
                saved.getEffectiveFrom()
        );
    }

    @Transactional(readOnly = true)
    public CurrencyDtos.CurrencyRateResponse getCurrentRate(String sourceCode, String targetCode) {
        Currency source = findByCodeOrThrow(sourceCode);
        Currency target;
        if (targetCode != null && !targetCode.isBlank()) {
            target = findByCodeOrThrow(targetCode);
        } else {
            target = currencyRepository.findByBaseCurrencyTrue()
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.NO_RATE_AVAILABLE, "No base currency configured"));
        }
        ExchangeRateResolution res = exchangeRateService.resolveRate(source, target, Instant.now());
        return new CurrencyDtos.CurrencyRateResponse(
                res.sourceCurrency().getCode(),
                res.targetCurrency().getCode(),
                MoneyUtils.formatRate(res.effectiveRate()),
                res.rateVersion(),
                res.viaBase(),
                res.resolvedAt()
        );
    }

    @Transactional(readOnly = true)
    public List<CurrencyDtos.RateHistoryItem> getRateHistory(String code) {
        Currency currency = findByCodeOrThrow(code);
        return rateVersionRepository.findByCurrencyIdOrderByVersionNumberDesc(currency.getId())
                .stream()
                .map(v -> new CurrencyDtos.RateHistoryItem(
                        v.getId(),
                        v.getVersionNumber(),
                        MoneyUtils.formatRate(v.getRateToBase()),
                        v.getEffectiveFrom(),
                        v.getEffectiveUntil(),
                        v.getCreatedBy(),
                        v.getCreatedAt()
                ))
                .toList();
    }

    public Currency findByCodeOrThrow(String code) {
        if (code == null || code.isBlank()) {
            throw new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency code is required");
        }
        return currencyRepository.findByCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found: " + code));
    }

    public void ensureSystemLedgerAccounts(Currency currency, Instant now) {
        for (SystemAccountType type : SystemAccountType.values()) {
            if (ledgerAccountRepository.findBySystemAccountTypeAndCurrencyId(type, currency.getId()).isEmpty()) {
                ledgerAccountRepository.save(LedgerAccount.forSystemAccount(
                        UUID.randomUUID().toString(), type, currency.getId(), now));
            }
        }
    }

    private void assertBaseCurrencyNotLocked() {
        if (ledgerTransactionRepository.count() > 0) {
            throw new UnitMeshException(
                    ErrorCode.BASE_CURRENCY_LOCKED,
                    "Base currency cannot be changed after ledger transactions exist"
            );
        }
    }

    private CurrencyStatus parseStatus(String raw) {
        try {
            return CurrencyStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid currency status: " + raw);
        }
    }

    public CurrencyDtos.CurrencyResponse toResponse(Currency c, Instant at) {
        String rateToBase = exchangeRateService.resolveRateToBase(c, at)
                .map(MoneyUtils::formatRate)
                .orElse(null);
        return new CurrencyDtos.CurrencyResponse(
                c.getId(),
                c.getCode(),
                c.getName(),
                c.getSymbol(),
                c.getDecimalPlaces(),
                c.getCurrencyType().name(),
                c.getOwnerUserId(),
                c.isBaseCurrency(),
                c.getMaxSupply() != null ? MoneyUtils.format(c.getMaxSupply(), c.getDecimalPlaces()) : null,
                c.isTransfersEnabled(),
                c.getStatus().name(),
                rateToBase,
                c.getCreatedAt(),
                c.getUpdatedAt()
        );
    }
}
