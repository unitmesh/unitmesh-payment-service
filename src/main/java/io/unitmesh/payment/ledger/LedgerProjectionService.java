package io.unitmesh.payment.ledger;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountBalance;
import io.unitmesh.payment.account.AccountBalanceRepository;
import io.unitmesh.payment.account.AccountRepository;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Rebuilds and verifies cached account_balances projections from immutable ledger_entries.
 * Dry-run by default; repair mode requires an explicit flag and mandatory audit reason.
 */
@Service
public class LedgerProjectionService {

    private final AccountRepository accountRepository;
    private final AccountBalanceRepository accountBalanceRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final CurrencyRepository currencyRepository;
    private final AuditService auditService;

    public LedgerProjectionService(
            AccountRepository accountRepository,
            AccountBalanceRepository accountBalanceRepository,
            LedgerEntryRepository ledgerEntryRepository,
            CurrencyRepository currencyRepository,
            AuditService auditService) {
        this.accountRepository = accountRepository;
        this.accountBalanceRepository = accountBalanceRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.currencyRepository = currencyRepository;
        this.auditService = auditService;
    }

    public record DriftItem(
            String accountId,
            String accountNumber,
            String currency,
            String expectedBalance,
            String actualBalance,
            String difference,
            boolean repaired
    ) {}

    public record RebuildReport(
            boolean repairMode,
            int totalAccountsChecked,
            int driftedAccountsCount,
            int repairedAccountsCount,
            int unbalancedTransactionsCount,
            List<DriftItem> drifts,
            Instant checkedAt
    ) {}

    @Transactional
    public RebuildReport verifyAndOptionallyRepair(boolean repair, String reason, String actorId) {
        if (repair && (reason == null || reason.isBlank())) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Reason is required when running projection rebuild in repair mode");
        }

        List<Account> allAccounts = accountRepository.findAll();
        Map<String, Currency> currenciesById = currencyRepository.findAll().stream()
                .collect(Collectors.toMap(Currency::getId, Function.identity()));
        Map<String, AccountBalance> projectionsByAccountId = accountBalanceRepository.findAll().stream()
                .collect(Collectors.toMap(AccountBalance::getAccountId, Function.identity()));

        Map<String, BigDecimal> ledgerBalances = new HashMap<>();
        for (Object[] row : ledgerEntryRepository.computeAllUserAccountBalances()) {
            String accountId = (String) row[0];
            BigDecimal computed = row[1] instanceof BigDecimal bd ? bd : new BigDecimal(row[1].toString());
            ledgerBalances.put(accountId, computed);
        }

        List<DriftItem> drifts = new ArrayList<>();
        int repairedCount = 0;
        Instant now = Instant.now();

        for (Account account : allAccounts) {
            Currency currency = currenciesById.get(account.getCurrencyId());
            int dp = currency != null ? currency.getDecimalPlaces() : 2;
            String code = currency != null ? currency.getCode() : account.getCurrencyId();

            BigDecimal expected = ledgerBalances.getOrDefault(account.getId(), BigDecimal.ZERO);
            AccountBalance projection = projectionsByAccountId.get(account.getId());
            BigDecimal actual = projection != null ? projection.getAvailableBalance() : BigDecimal.ZERO;

            if (expected.compareTo(actual) != 0) {
                boolean wasRepaired = false;
                if (repair && projection != null && expected.compareTo(BigDecimal.ZERO) >= 0) {
                    AccountBalance locked = accountBalanceRepository.lockByAccountId(account.getId()).orElse(projection);
                    locked.applyBalanceUpdate(MoneyUtils.toDbScale(expected), now);
                    accountBalanceRepository.saveAndFlush(locked);
                    wasRepaired = true;
                    repairedCount++;
                }
                drifts.add(new DriftItem(
                        account.getId(),
                        account.getAccountNumber(),
                        code,
                        MoneyUtils.format(expected, dp),
                        MoneyUtils.format(actual, dp),
                        MoneyUtils.format(expected.subtract(actual), dp),
                        wasRepaired
                ));
            }
        }

        int unbalanced = ledgerEntryRepository.findUnbalancedTransactions().size();

        auditService.record(
                "ADMIN",
                actorId,
                repair ? "LEDGER_PROJECTION_REPAIR" : "LEDGER_PROJECTION_VERIFY",
                "LEDGER",
                null,
                Map.of(
                        "repair", repair,
                        "reason", reason != null ? reason : "",
                        "checked", allAccounts.size(),
                        "drifted", drifts.size(),
                        "repaired", repairedCount,
                        "unbalancedTransactions", unbalanced
                )
        );

        return new RebuildReport(repair, allAccounts.size(), drifts.size(), repairedCount, unbalanced, drifts, now);
    }
}
