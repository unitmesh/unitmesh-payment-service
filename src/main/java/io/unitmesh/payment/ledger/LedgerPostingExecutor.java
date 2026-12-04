package io.unitmesh.payment.ledger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.unitmesh.payment.account.AccountBalance;
import io.unitmesh.payment.account.AccountBalanceRepository;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.outbox.OutboxService;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Transactional inner executor for LedgerPostingService so the outer service can
 * gracefully catch concurrent duplicate Idempotency-Key constraint races after rollback.
 */
@Component
class LedgerPostingExecutor {

    private static final DateTimeFormatter REF_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final CurrencyRepository currencyRepository;
    private final AccountBalanceRepository accountBalanceRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerTransactionRepository ledgerTransactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final PostingPreCommitHook preCommitHook;
    private final ObjectMapper objectMapper;

    LedgerPostingExecutor(
            CurrencyRepository currencyRepository,
            AccountBalanceRepository accountBalanceRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerTransactionRepository ledgerTransactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            IdempotencyService idempotencyService,
            OutboxService outboxService,
            PostingPreCommitHook preCommitHook,
            ObjectMapper objectMapper) {
        this.currencyRepository = currencyRepository;
        this.accountBalanceRepository = accountBalanceRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerTransactionRepository = ledgerTransactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencyService = idempotencyService;
        this.outboxService = outboxService;
        this.preCommitHook = preCommitHook;
        this.objectMapper = objectMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public <T> T executeInTransaction(PostingCommand command, Class<T> responseType) {
        // 1. Validate command shape, amounts, currency precision, and debit == credit per currency
        validateCommandLines(command);

        // 2. Lock all affected user account_balances rows in deterministic ascending account_id order
        List<String> sortedAccountIds = command.lines().stream()
                .filter(PostingLine::isUserAccount)
                .map(PostingLine::accountId)
                .distinct()
                .sorted()
                .toList();

        Map<String, AccountBalance> lockedBalances = new LinkedHashMap<>();
        if (!sortedAccountIds.isEmpty()) {
            List<AccountBalance> locked = accountBalanceRepository.lockByAccountIdInOrderByAccountIdAsc(sortedAccountIds);
            for (AccountBalance ab : locked) {
                lockedBalances.put(ab.getAccountId(), ab);
            }
            if (lockedBalances.size() != sortedAccountIds.size()) {
                throw new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "One or more accounts do not exist");
            }
        }

        // 3. Re-check idempotency under lock (sees committed concurrent requests in READ_COMMITTED)
        Optional<IdempotencyRecord> existing = idempotencyService.findExistingOrConflict(
                command.principalType(),
                command.principalId(),
                command.endpoint(),
                command.idempotencyKey(),
                command.requestHash()
        );
        if (existing.isPresent()) {
            return idempotencyService.deserialize(existing.get(), responseType);
        }

        // 4. Execute domain-specific under-lock validation (e.g. minting limits, max supply, not already reversed)
        if (command.underLockValidator() != null) {
            command.underLockValidator().run();
        }

        // 5. Compute net balance changes for each user account and enforce non-negative invariant under lock
        Map<String, BigDecimal> deltas = new HashMap<>();
        for (PostingLine line : command.lines()) {
            if (line.isUserAccount()) {
                BigDecimal signedDelta = line.entryType() == EntryType.CREDIT
                        ? line.amount()
                        : line.amount().negate();
                deltas.merge(line.accountId(), signedDelta, BigDecimal::add);
            }
        }

        Map<String, BigDecimal> newBalances = new LinkedHashMap<>();
        for (String accountId : sortedAccountIds) {
            AccountBalance ab = lockedBalances.get(accountId);
            BigDecimal current = ab.getAvailableBalance();
            BigDecimal delta = deltas.getOrDefault(accountId, BigDecimal.ZERO);
            BigDecimal updated = current.add(delta);
            if (updated.compareTo(BigDecimal.ZERO) < 0) {
                throw new UnitMeshException(
                        ErrorCode.INSUFFICIENT_BALANCE,
                        "Insufficient account balance"
                );
            }
            newBalances.put(accountId, updated);
        }

        Instant now = Instant.now();
        String txId = UUID.randomUUID().toString();
        String reference = generateReference(command.transactionType(), now);
        MDC.put("ledgerRef", reference);

        // 6. Insert ledger_transaction as PENDING
        String metadataJson = serializeMetadata(command.metadata());
        LedgerTransaction tx = new LedgerTransaction(
                txId,
                reference,
                command.transactionType(),
                TransactionStatus.PENDING,
                command.initiatorUserId(),
                command.initiatorProjectId(),
                command.primaryCurrencyId(),
                command.idempotencyKey(),
                command.description(),
                metadataJson,
                command.originalTransactionId(),
                command.sourceCurrencyId(),
                command.targetCurrencyId(),
                command.sourceAmount(),
                command.targetAmount(),
                command.exchangeRate(),
                command.rateVersion(),
                command.roundingMethod(),
                now
        );
        ledgerTransactionRepository.saveAndFlush(tx);

        // 7. Resolve ledger accounts (lazily creating system ledger accounts if needed) & insert immutable entries
        List<LedgerEntry> entries = new ArrayList<>(command.lines().size());
        Map<String, BigDecimal> debitsByCurrency = new HashMap<>();
        Map<String, BigDecimal> creditsByCurrency = new HashMap<>();

        for (PostingLine line : command.lines()) {
            LedgerAccount ledgerAccount = resolveLedgerAccount(line, now);
            BigDecimal amount = MoneyUtils.toDbScale(line.amount());
            LedgerEntry entry = new LedgerEntry(
                    UUID.randomUUID().toString(),
                    tx.getId(),
                    ledgerAccount.getId(),
                    line.currencyId(),
                    line.entryType(),
                    amount,
                    now
            );
            entries.add(entry);
            if (line.entryType() == EntryType.DEBIT) {
                debitsByCurrency.merge(line.currencyId(), amount, BigDecimal::add);
            } else {
                creditsByCurrency.merge(line.currencyId(), amount, BigDecimal::add);
            }
        }

        // 8. Double-entry accounting assertion: sum(DEBIT) == sum(CREDIT) per currency BEFORE marking POSTED
        assertBalancedPerCurrency(debitsByCurrency, creditsByCurrency);

        ledgerEntryRepository.saveAllAndFlush(entries);

        // 9. Mark transaction POSTED
        tx.markPosted(Instant.now());
        ledgerTransactionRepository.saveAndFlush(tx);

        // If this is a REVERSAL, mark the original transaction REVERSED
        if (command.transactionType() == TransactionType.REVERSAL && command.originalTransactionId() != null) {
            LedgerTransaction original = ledgerTransactionRepository.findById(command.originalTransactionId())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Original transaction not found"));
            original.markReversed();
            ledgerTransactionRepository.saveAndFlush(original);
        }

        // 10. Update account_balances projections with optimistic version increment
        for (String accountId : sortedAccountIds) {
            AccountBalance ab = lockedBalances.get(accountId);
            ab.applyBalanceUpdate(MoneyUtils.toDbScale(newBalances.get(accountId)), now);
            accountBalanceRepository.saveAndFlush(ab);
        }

        // 11. Invoke pre-commit hook (no-op in prod; enables atomic rollback failure injection tests)
        preCommitHook.beforeCommit(tx);

        // 12. Build response & persist idempotency record + outbox events in the SAME transaction
        PostingCommand.PostingOutcome outcome = new PostingCommand.PostingOutcome(tx, entries, newBalances);
        Object responseObj = command.responseBuilder().apply(outcome);

        idempotencyService.saveRecord(
                command.principalType(),
                command.principalId(),
                command.endpoint(),
                command.idempotencyKey(),
                command.requestHash(),
                200,
                responseObj,
                now
        );

        if (command.outboxEvents() != null) {
            for (PostingCommand.OutboxEventSpec spec : command.outboxEvents()) {
                Map<String, Object> payload = spec.payloadBuilder().apply(outcome);
                outboxService.enqueue(spec.aggregateType(), tx.getId(), spec.eventType(), payload);
            }
        }

        return responseType.cast(responseObj);
    }

    private void validateCommandLines(PostingCommand command) {
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new IllegalArgumentException("Posting command must contain at least one ledger line");
        }
        Map<String, Currency> currencyCache = new HashMap<>();
        Map<String, BigDecimal> debits = new HashMap<>();
        Map<String, BigDecimal> credits = new HashMap<>();

        for (PostingLine line : command.lines()) {
            Currency currency = currencyCache.computeIfAbsent(line.currencyId(), id ->
                    currencyRepository.findById(id)
                            .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found")));
            MoneyUtils.validatePositiveAndPrecision(line.amount(), currency.getDecimalPlaces(), currency.getCode());

            if (line.entryType() == EntryType.DEBIT) {
                debits.merge(line.currencyId(), line.amount(), BigDecimal::add);
            } else {
                credits.merge(line.currencyId(), line.amount(), BigDecimal::add);
            }
        }

        assertBalancedPerCurrency(debits, credits);
    }

    private void assertBalancedPerCurrency(Map<String, BigDecimal> debits, Map<String, BigDecimal> credits) {
        Set<String> allCurrencies = new HashSet<>();
        allCurrencies.addAll(debits.keySet());
        allCurrencies.addAll(credits.keySet());

        for (String currencyId : allCurrencies) {
            BigDecimal debitSum = debits.getOrDefault(currencyId, BigDecimal.ZERO);
            BigDecimal creditSum = credits.getOrDefault(currencyId, BigDecimal.ZERO);
            if (debitSum.compareTo(creditSum) != 0) {
                throw new IllegalStateException(
                        "Unbalanced ledger posting for currency " + currencyId
                                + ": debits=" + debitSum.toPlainString()
                                + ", credits=" + creditSum.toPlainString());
            }
        }
    }

    private LedgerAccount resolveLedgerAccount(PostingLine line, Instant now) {
        if (line.isUserAccount()) {
            return ledgerAccountRepository.findByAccountId(line.accountId())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Ledger account not found for account " + line.accountId()));
        }
        return getOrCreateSystemLedgerAccount(line.systemAccountType(), line.currencyId(), now);
    }

    private LedgerAccount getOrCreateSystemLedgerAccount(SystemAccountType type, String currencyId, Instant now) {
        return ledgerAccountRepository.findBySystemAccountTypeAndCurrencyId(type, currencyId)
                .orElseGet(() -> {
                    try {
                        LedgerAccount created = LedgerAccount.forSystemAccount(UUID.randomUUID().toString(), type, currencyId, now);
                        return ledgerAccountRepository.saveAndFlush(created);
                    } catch (DataIntegrityViolationException ex) {
                        return ledgerAccountRepository.findBySystemAccountTypeAndCurrencyId(type, currencyId)
                                .orElseThrow(() -> ex);
                    }
                });
    }

    private String generateReference(TransactionType type, Instant now) {
        String prefix = switch (type) {
            case MINT -> "MNT";
            case TRANSFER -> "TRF";
            case CURRENCY_CONVERSION -> "CNV";
            case BURN -> "BRN";
            case REVERSAL -> "REV";
            case ADJUSTMENT -> "ADJ";
        };
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return prefix + "-" + REF_DATE.format(now) + "-" + suffix;
    }

    private String serializeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize transaction metadata", ex);
        }
    }
}
