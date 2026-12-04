package io.unitmesh.payment.transaction;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountRepository;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.ledger.*;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.security.UserStatusCache;
import io.unitmesh.payment.security.UserStatusCacheRepository;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class TransactionQueryService {

    private final AccountRepository accountRepository;
    private final AccountService accountService;
    private final CurrencyRepository currencyRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final UserStatusCacheRepository userStatusCacheRepository;

    public TransactionQueryService(
            AccountRepository accountRepository,
            AccountService accountService,
            CurrencyRepository currencyRepository,
            LedgerAccountRepository ledgerAccountRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            UserStatusCacheRepository userStatusCacheRepository) {
        this.accountRepository = accountRepository;
        this.accountService = accountService;
        this.currencyRepository = currencyRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.userStatusCacheRepository = userStatusCacheRepository;
    }

    @Transactional(readOnly = true)
    public Page<TransactionDtos.TransactionResponse> listTransactions(
            UnitMeshPrincipal principal,
            Instant from,
            Instant to,
            String currencyCode,
            String type,
            String status,
            String direction,
            int page,
            int size,
            String sortParam) {

        List<Account> ownedAccounts = resolveCallerAccounts(principal);
        if (ownedAccounts.isEmpty()) {
            return Page.empty(buildPageable(page, size, sortParam));
        }

        List<String> accountIds = ownedAccounts.stream().map(Account::getId).toList();
        List<LedgerAccount> ledgerAccounts = ledgerAccountRepository.findByAccountIdIn(accountIds);
        Set<String> callerLedgerAccountIds = ledgerAccounts.stream().map(LedgerAccount::getId).collect(Collectors.toSet());

        return queryTransactionsForLedgerAccounts(
                callerLedgerAccountIds, from, to, currencyCode, type, status, direction, page, size, sortParam);
    }

    @Transactional(readOnly = true)
    public Page<TransactionDtos.TransactionResponse> listAccountTransactions(
            UnitMeshPrincipal principal,
            String accountId,
            Instant from,
            Instant to,
            String type,
            String status,
            String direction,
            int page,
            int size,
            String sortParam) {

        Account account = accountService.requireAccessibleAccount(principal, accountId, "transactions:read", "accounts:read");
        LedgerAccount la = ledgerAccountRepository.findByAccountId(account.getId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Ledger account not found"));

        return queryTransactionsForLedgerAccounts(
                Set.of(la.getId()), from, to, null, type, status, direction, page, size, sortParam);
    }

    @Transactional(readOnly = true)
    public TransactionDtos.TransactionResponse getTransactionByReference(UnitMeshPrincipal principal, String reference) {
        LedgerTransaction tx = transactionRepository.findByReference(reference)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Transaction not found"));

        List<LedgerEntry> entries = entryRepository.findByTransactionIdOrderByCreatedAtAsc(tx.getId());
        Set<String> callerLedgerAccountIds;
        if (principal.isAdmin()) {
            callerLedgerAccountIds = Set.of();
        } else {
            List<Account> ownedAccounts = resolveCallerAccounts(principal);
            List<String> accIds = ownedAccounts.stream().map(Account::getId).toList();
            callerLedgerAccountIds = ledgerAccountRepository.findByAccountIdIn(accIds).stream()
                    .map(LedgerAccount::getId).collect(Collectors.toSet());
            boolean touchesCaller = entries.stream().anyMatch(e -> callerLedgerAccountIds.contains(e.getLedgerAccountId()));
            if (!touchesCaller) {
                throw new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Transaction not found");
            }
        }

        return mapTransactions(List.of(tx), callerLedgerAccountIds).getFirst();
    }

    @Transactional(readOnly = true)
    public Page<TransactionDtos.TransactionResponse> listAllTransactionsAdmin(
            Instant from,
            Instant to,
            String currencyCode,
            String type,
            String status,
            int page,
            int size,
            String sortParam) {

        Pageable pageable = buildPageable(page, size, sortParam);
        Currency currency = resolveOptionalCurrency(currencyCode);
        TransactionType txType = parseOptionalEnum(type, TransactionType.class, "type");
        TransactionStatus txStatus = parseOptionalEnum(status, TransactionStatus.class, "status");

        Page<LedgerTransaction> txPage = transactionRepository.findAll((root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            if (currency != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("currencyId"), currency.getId()),
                        cb.equal(root.get("sourceCurrencyId"), currency.getId()),
                        cb.equal(root.get("targetCurrencyId"), currency.getId())
                ));
            }
            if (txType != null) {
                predicates.add(cb.equal(root.get("transactionType"), txType));
            }
            if (txStatus != null) {
                predicates.add(cb.equal(root.get("status"), txStatus));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, pageable);

        List<TransactionDtos.TransactionResponse> mapped = mapTransactions(txPage.getContent(), Set.of());
        return new PageImpl<>(mapped, pageable, txPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public TransactionDtos.TransactionWithEntriesResponse getTransactionEntriesAdmin(String transactionId) {
        LedgerTransaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Transaction not found"));

        List<LedgerEntry> entries = entryRepository.findByTransactionIdOrderByCreatedAtAsc(tx.getId());
        Map<String, Currency> currencies = currencyRepository.findAll().stream()
                .collect(Collectors.toMap(Currency::getId, Function.identity()));
        Set<String> laIds = entries.stream().map(LedgerEntry::getLedgerAccountId).collect(Collectors.toSet());
        Map<String, LedgerAccount> laMap = ledgerAccountRepository.findAllById(laIds).stream()
                .collect(Collectors.toMap(LedgerAccount::getId, Function.identity()));
        Set<String> accIds = laMap.values().stream()
                .map(LedgerAccount::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Account> accMap = accIds.isEmpty()
                ? Map.of()
                : accountRepository.findByIdIn(accIds).stream().collect(Collectors.toMap(Account::getId, Function.identity()));

        List<TransactionDtos.LedgerEntryResponse> entryDtos = entries.stream().map(e -> {
            LedgerAccount la = laMap.get(e.getLedgerAccountId());
            Account acc = (la != null && la.getAccountId() != null) ? accMap.get(la.getAccountId()) : null;
            Currency c = currencies.get(e.getCurrencyId());
            int dp = c != null ? c.getDecimalPlaces() : 2;
            return new TransactionDtos.LedgerEntryResponse(
                    e.getId(),
                    e.getTransactionId(),
                    e.getLedgerAccountId(),
                    acc != null ? acc.getId() : null,
                    acc != null ? acc.getAccountNumber() : null,
                    la != null && la.getSystemAccountType() != null ? la.getSystemAccountType().name() : null,
                    c != null ? c.getCode() : e.getCurrencyId(),
                    e.getEntryType().name(),
                    MoneyUtils.format(e.getAmount(), dp),
                    e.getCreatedAt()
            );
        }).toList();

        TransactionDtos.TransactionResponse txDto = mapTransactions(List.of(tx), Set.of()).getFirst();
        return new TransactionDtos.TransactionWithEntriesResponse(txDto, entryDtos);
    }

    private Page<TransactionDtos.TransactionResponse> queryTransactionsForLedgerAccounts(
            Set<String> callerLedgerAccountIds,
            Instant from,
            Instant to,
            String currencyCode,
            String type,
            String status,
            String direction,
            int page,
            int size,
            String sortParam) {

        Pageable pageable = buildPageable(page, size, sortParam);
        if (callerLedgerAccountIds.isEmpty()) {
            return Page.empty(pageable);
        }

        Currency currency = resolveOptionalCurrency(currencyCode);
        TransactionType txType = parseOptionalEnum(type, TransactionType.class, "type");
        TransactionStatus txStatus = parseOptionalEnum(status, TransactionStatus.class, "status");
        EntryType entryTypeFilter = null;
        if (direction != null && !direction.isBlank()) {
            if ("INCOMING".equalsIgnoreCase(direction.trim())) {
                entryTypeFilter = EntryType.CREDIT;
            } else if ("OUTGOING".equalsIgnoreCase(direction.trim())) {
                entryTypeFilter = EntryType.DEBIT;
            } else {
                throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid direction filter; expected INCOMING or OUTGOING");
            }
        }

        List<String> matchingIds = transactionRepository.findMatchingTransactionIds(
                callerLedgerAccountIds,
                from,
                to,
                currency != null ? currency.getId() : null,
                txType,
                txStatus,
                entryTypeFilter
        );

        if (matchingIds.isEmpty()) {
            return Page.empty(pageable);
        }

        Page<LedgerTransaction> txPage = transactionRepository.findByIdIn(matchingIds, pageable);
        List<TransactionDtos.TransactionResponse> responses = mapTransactions(txPage.getContent(), callerLedgerAccountIds);
        return new PageImpl<>(responses, pageable, txPage.getTotalElements());
    }

    private List<TransactionDtos.TransactionResponse> mapTransactions(
            List<LedgerTransaction> transactions,
            Set<String> callerLedgerAccountIds) {
        if (transactions.isEmpty()) {
            return List.of();
        }

        List<String> txIds = transactions.stream().map(LedgerTransaction::getId).toList();
        Map<String, List<LedgerEntry>> entriesByTx = entryRepository.findByTransactionIdIn(txIds).stream()
                .collect(Collectors.groupingBy(LedgerEntry::getTransactionId));

        Set<String> laIds = entriesByTx.values().stream()
                .flatMap(List::stream)
                .map(LedgerEntry::getLedgerAccountId)
                .collect(Collectors.toSet());
        Map<String, LedgerAccount> laMap = ledgerAccountRepository.findAllById(laIds).stream()
                .collect(Collectors.toMap(LedgerAccount::getId, Function.identity()));

        Set<String> accountIds = laMap.values().stream()
                .map(LedgerAccount::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Account> accountMap = accountIds.isEmpty()
                ? Map.of()
                : accountRepository.findByIdIn(accountIds).stream().collect(Collectors.toMap(Account::getId, Function.identity()));

        Set<String> ownerIds = accountMap.values().stream()
                .map(Account::getOwnerUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, UserStatusCache> userMap = ownerIds.isEmpty()
                ? Map.of()
                : userStatusCacheRepository.findAllById(ownerIds).stream()
                .collect(Collectors.toMap(UserStatusCache::getUserId, Function.identity()));

        Map<String, Currency> currencyMap = currencyRepository.findAll().stream()
                .collect(Collectors.toMap(Currency::getId, Function.identity()));

        return transactions.stream().map(tx -> {
            List<LedgerEntry> txEntries = entriesByTx.getOrDefault(tx.getId(), List.of());
            Currency primaryCcy = currencyMap.get(tx.getCurrencyId());
            int primaryDp = primaryCcy != null ? primaryCcy.getDecimalPlaces() : 2;

            // Identify primary debit (sender) and credit (receiver)
            LedgerEntry debitEntry = txEntries.stream()
                    .filter(e -> e.getEntryType() == EntryType.DEBIT && e.getCurrencyId().equals(tx.getCurrencyId()))
                    .findFirst().orElse(null);
            LedgerEntry creditEntry = txEntries.stream()
                    .filter(e -> e.getEntryType() == EntryType.CREDIT &&
                            (tx.getTargetCurrencyId() != null ? e.getCurrencyId().equals(tx.getTargetCurrencyId()) : e.getCurrencyId().equals(tx.getCurrencyId())))
                    .findFirst().orElse(null);

            BigDecimal amount = tx.getSourceAmount() != null
                    ? tx.getSourceAmount()
                    : (debitEntry != null ? debitEntry.getAmount() : BigDecimal.ZERO);

            String directionStr = computeDirection(txEntries, callerLedgerAccountIds);

            Currency srcCcy = tx.getSourceCurrencyId() != null ? currencyMap.get(tx.getSourceCurrencyId()) : null;
            Currency tgtCcy = tx.getTargetCurrencyId() != null ? currencyMap.get(tx.getTargetCurrencyId()) : null;

            return new TransactionDtos.TransactionResponse(
                    tx.getId(),
                    tx.getReference(),
                    tx.getTransactionType().name(),
                    tx.getStatus().name(),
                    directionStr,
                    primaryCcy != null ? primaryCcy.getCode() : tx.getCurrencyId(),
                    MoneyUtils.format(amount, primaryDp),
                    toCounterparty(debitEntry, laMap, accountMap, userMap),
                    toCounterparty(creditEntry, laMap, accountMap, userMap),
                    tx.getDescription(),
                    tx.getOriginalTransactionId(),
                    srcCcy != null ? srcCcy.getCode() : null,
                    tgtCcy != null ? tgtCcy.getCode() : null,
                    tx.getSourceAmount() != null && srcCcy != null ? MoneyUtils.format(tx.getSourceAmount(), srcCcy.getDecimalPlaces()) : null,
                    tx.getTargetAmount() != null && tgtCcy != null ? MoneyUtils.format(tx.getTargetAmount(), tgtCcy.getDecimalPlaces()) : null,
                    tx.getExchangeRate() != null ? MoneyUtils.formatRate(tx.getExchangeRate()) : null,
                    tx.getRateVersion(),
                    tx.getRoundingMethod(),
                    tx.getCreatedAt(),
                    tx.getPostedAt()
            );
        }).toList();
    }

    private String computeDirection(List<LedgerEntry> entries, Set<String> callerLedgerAccountIds) {
        if (callerLedgerAccountIds == null || callerLedgerAccountIds.isEmpty()) {
            return null;
        }
        boolean hasDebit = entries.stream()
                .anyMatch(e -> e.getEntryType() == EntryType.DEBIT && callerLedgerAccountIds.contains(e.getLedgerAccountId()));
        boolean hasCredit = entries.stream()
                .anyMatch(e -> e.getEntryType() == EntryType.CREDIT && callerLedgerAccountIds.contains(e.getLedgerAccountId()));
        if (hasDebit && hasCredit) {
            return "SELF";
        }
        if (hasCredit) {
            return "INCOMING";
        }
        if (hasDebit) {
            return "OUTGOING";
        }
        return null;
    }

    private TransactionDtos.CounterpartyInfo toCounterparty(
            LedgerEntry entry,
            Map<String, LedgerAccount> laMap,
            Map<String, Account> accountMap,
            Map<String, UserStatusCache> userMap) {
        if (entry == null) {
            return null;
        }
        LedgerAccount la = laMap.get(entry.getLedgerAccountId());
        if (la == null) {
            return null;
        }
        if (la.isSystemAccount()) {
            return new TransactionDtos.CounterpartyInfo("SYSTEM_ACCOUNT", null, null, null, null, la.getSystemAccountType().name());
        }
        Account acc = accountMap.get(la.getAccountId());
        if (acc == null) {
            return null;
        }
        UserStatusCache user = userMap.get(acc.getOwnerUserId());
        return new TransactionDtos.CounterpartyInfo(
                "USER_ACCOUNT",
                acc.getAccountNumber(),
                acc.getAccountName(),
                user != null ? user.getUsername() : null,
                user != null ? user.getDisplayName() : null,
                null
        );
    }

    private List<Account> resolveCallerAccounts(UnitMeshPrincipal principal) {
        if (principal.isProject()) {
            if (!principal.hasScope("transactions:read")) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: transactions:read");
            }
            return accountRepository.findByProjectIdOrderByCreatedAtDesc(principal.projectId());
        }
        if (principal.isDelegated() && !principal.hasScope("transactions:read")) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing delegated scope: transactions:read");
        }
        return accountRepository.findByOwnerUserIdOrderByCreatedAtDesc(principal.userId());
    }

    private Currency resolveOptionalCurrency(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return currencyRepository.findByCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found: " + code));
    }

    private <E extends Enum<E>> E parseOptionalEnum(String raw, Class<E> enumType, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Invalid " + field + " value: " + raw);
        }
    }

    private Pageable buildPageable(int page, int size, String sortParam) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");
        if (sortParam != null && !sortParam.isBlank()) {
            String[] parts = sortParam.split(",");
            String field = parts[0].trim();
            if (Set.of("createdAt", "postedAt", "reference", "transactionType", "status").contains(field)) {
                Sort.Direction dir = (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim()))
                        ? Sort.Direction.ASC
                        : Sort.Direction.DESC;
                sort = Sort.by(dir, field);
            }
        }
        return PageRequest.of(safePage, safeSize, sort);
    }
}
