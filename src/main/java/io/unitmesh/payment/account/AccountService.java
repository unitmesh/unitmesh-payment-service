package io.unitmesh.payment.account;

import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.currency.CurrencyService;
import io.unitmesh.payment.currency.CurrencyStatus;
import io.unitmesh.payment.ledger.LedgerAccount;
import io.unitmesh.payment.ledger.LedgerAccountRepository;
import io.unitmesh.payment.outbox.OutboxService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final AccountBalanceRepository accountBalanceRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final CurrencyRepository currencyRepository;
    private final CurrencyService currencyService;
    private final AccountNumberGenerator accountNumberGenerator;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public AccountService(
            AccountRepository accountRepository,
            AccountBalanceRepository accountBalanceRepository,
            LedgerAccountRepository ledgerAccountRepository,
            CurrencyRepository currencyRepository,
            CurrencyService currencyService,
            AccountNumberGenerator accountNumberGenerator,
            OutboxService outboxService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.accountRepository = accountRepository;
        this.accountBalanceRepository = accountBalanceRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.currencyRepository = currencyRepository;
        this.currencyService = currencyService;
        this.accountNumberGenerator = accountNumberGenerator;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    @Transactional
    public AccountDtos.AccountResponse createAccount(UnitMeshPrincipal principal, AccountDtos.CreateAccountRequest req) {
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);

        AccountType accountType;
        String ownerUserId;
        String projectId = null;

        if (principal.isProject()) {
            if (!principal.hasScope("accounts:create")) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: accounts:create");
            }
            accountType = AccountType.APPLICATION;
            projectId = principal.projectId();
            ownerUserId = principal.ownerUserId() != null ? principal.ownerUserId() : principal.projectId();
        } else {
            if (principal.isDelegated() && !principal.hasScope("accounts:create")) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing delegated scope: accounts:create");
            }
            accountType = AccountType.PERSONAL;
            ownerUserId = principal.userId();
        }

        return createAccountInternal(ownerUserId, projectId, accountType, req.currencyCode(), req.accountName(),
                principal.principalType(), principal.principalId());
    }

    @Transactional
    public AccountDtos.AccountResponse createProjectAccountInternal(AccountDtos.InternalCreateProjectAccountRequest req) {
        securityContextHelper.checkOwnerNotSuspended(req.ownerUserId());
        return createAccountInternal(
                req.ownerUserId(),
                req.projectId(),
                AccountType.APPLICATION,
                req.currencyCode(),
                req.accountName(),
                "INTERNAL_SERVICE",
                req.projectId()
        );
    }

    private AccountDtos.AccountResponse createAccountInternal(
            String ownerUserId,
            String projectId,
            AccountType accountType,
            String currencyCode,
            String accountName,
            String actorType,
            String actorId) {
        Currency currency = currencyService.findByCodeOrThrow(currencyCode);
        if (currency.getStatus() != CurrencyStatus.ACTIVE) {
            throw new UnitMeshException(ErrorCode.CURRENCY_INACTIVE, "Currency is inactive: " + currency.getCode());
        }

        String accountNumber = generateUniqueAccountNumber();
        Instant now = Instant.now();
        String accountId = UUID.randomUUID().toString();
        String name = (accountName != null && !accountName.isBlank())
                ? accountName.trim()
                : currency.getCode() + " " + (accountType == AccountType.APPLICATION ? "App Account" : "Account");

        Account account = new Account(
                accountId,
                accountNumber,
                ownerUserId,
                projectId,
                currency.getId(),
                accountType,
                name,
                AccountStatus.ACTIVE,
                now
        );
        accountRepository.saveAndFlush(account);

        AccountBalance balance = new AccountBalance(accountId, MoneyUtils.toDbScale(BigDecimal.ZERO), 0L, now);
        accountBalanceRepository.saveAndFlush(balance);

        LedgerAccount ledgerAccount = LedgerAccount.forUserAccount(UUID.randomUUID().toString(), accountId, currency.getId(), now);
        ledgerAccountRepository.saveAndFlush(ledgerAccount);

        Map<String, Object> outboxPayload = new LinkedHashMap<>();
        outboxPayload.put("accountId", account.getId());
        outboxPayload.put("accountNumber", account.getAccountNumber());
        outboxPayload.put("ownerUserId", account.getOwnerUserId());
        outboxPayload.put("projectId", account.getProjectId());
        outboxPayload.put("currency", currency.getCode());
        outboxPayload.put("accountType", account.getAccountType().name());
        outboxPayload.put("status", account.getStatus().name());
        outboxService.enqueue("ACCOUNT", account.getId(), "account.created", outboxPayload);

        auditService.record(actorType, actorId, "ACCOUNT_CREATED", "ACCOUNT", account.getId(),
                Map.of("accountNumber", accountNumber, "currency", currency.getCode(), "accountType", accountType.name()));

        return toResponse(account, currency, balance);
    }

    @Transactional(readOnly = true)
    public List<AccountDtos.AccountResponse> listAccounts(
            UnitMeshPrincipal principal,
            String currencyFilter,
            String statusFilter,
            String typeFilter) {
        List<Account> accounts;
        if (principal.isProject()) {
            if (!principal.hasScope("accounts:read") && !principal.hasScope("balances:read")) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: accounts:read or balances:read");
            }
            accounts = accountRepository.findByProjectIdOrderByCreatedAtDesc(principal.projectId());
        } else {
            if (principal.isDelegated() && !principal.hasScope("accounts:read") && !principal.hasScope("balances:read")) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing delegated scope: accounts:read or balances:read");
            }
            accounts = accountRepository.findByOwnerUserIdOrderByCreatedAtDesc(principal.userId());
        }

        Map<String, Currency> currenciesById = loadCurrenciesMap(accounts);
        Map<String, AccountBalance> balancesByAccountId = loadBalancesMap(accounts);

        return accounts.stream()
                .filter(a -> {
                    if (currencyFilter != null && !currencyFilter.isBlank()) {
                        Currency c = currenciesById.get(a.getCurrencyId());
                        if (c == null || !c.getCode().equalsIgnoreCase(currencyFilter.trim())) {
                            return false;
                        }
                    }
                    if (statusFilter != null && !statusFilter.isBlank()) {
                        if (!a.getStatus().name().equalsIgnoreCase(statusFilter.trim())) {
                            return false;
                        }
                    }
                    if (typeFilter != null && !typeFilter.isBlank()) {
                        if (!a.getAccountType().name().equalsIgnoreCase(typeFilter.trim())) {
                            return false;
                        }
                    }
                    return true;
                })
                .map(a -> toResponse(a, currenciesById.get(a.getCurrencyId()), balancesByAccountId.get(a.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AccountDtos.AccountResponse> listProjectAccountsInternal(String projectId) {
        List<Account> accounts = accountRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        Map<String, Currency> currenciesById = loadCurrenciesMap(accounts);
        Map<String, AccountBalance> balancesByAccountId = loadBalancesMap(accounts);
        return accounts.stream()
                .map(a -> toResponse(a, currenciesById.get(a.getCurrencyId()), balancesByAccountId.get(a.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountDtos.AccountResponse getAccountDetail(UnitMeshPrincipal principal, String accountId) {
        Account account = requireAccessibleAccount(principal, accountId, "accounts:read", "balances:read");
        Currency currency = currencyRepository.findById(account.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));
        AccountBalance balance = accountBalanceRepository.findById(account.getId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account balance not found"));
        return toResponse(account, currency, balance);
    }

    @Transactional
    public AccountDtos.AccountResponse closeAccountByOwner(UnitMeshPrincipal principal, String accountId) {
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);
        Account account = requireOwnedOrProjectAccount(principal, accountId);
        return closeAccountCore(account, principal.principalType(), principal.principalId());
    }

    @Transactional(readOnly = true)
    public Page<AccountDtos.AccountResponse> listAllAccountsAdmin(Pageable pageable) {
        Page<Account> page = accountRepository.findAllByOrderByCreatedAtDesc(pageable);
        Map<String, Currency> currenciesById = loadCurrenciesMap(page.getContent());
        Map<String, AccountBalance> balancesByAccountId = loadBalancesMap(page.getContent());
        return page.map(a -> toResponse(a, currenciesById.get(a.getCurrencyId()), balancesByAccountId.get(a.getId())));
    }

    @Transactional
    public AccountDtos.AccountResponse adminFreezeAccount(UnitMeshPrincipal admin, String accountId, String reason) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_CLOSED, "Cannot freeze a closed account");
        }
        account.setStatus(AccountStatus.FROZEN);
        account.setUpdatedAt(Instant.now());
        accountRepository.save(account);

        emitAccountUpdated(account, "FROZEN", reason);
        auditService.record("ADMIN", admin.userId(), "ACCOUNT_FROZEN", "ACCOUNT", account.getId(),
                Map.of("accountNumber", account.getAccountNumber(), "reason", reason != null ? reason : ""));

        Currency currency = currencyRepository.findById(account.getCurrencyId()).orElseThrow();
        AccountBalance balance = accountBalanceRepository.findById(account.getId()).orElseThrow();
        return toResponse(account, currency, balance);
    }

    @Transactional
    public AccountDtos.AccountResponse adminUnfreezeAccount(UnitMeshPrincipal admin, String accountId, String reason) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_CLOSED, "Cannot unfreeze a closed account");
        }
        account.setStatus(AccountStatus.ACTIVE);
        account.setUpdatedAt(Instant.now());
        accountRepository.save(account);

        emitAccountUpdated(account, "ACTIVE", reason);
        auditService.record("ADMIN", admin.userId(), "ACCOUNT_UNFROZEN", "ACCOUNT", account.getId(),
                Map.of("accountNumber", account.getAccountNumber(), "reason", reason != null ? reason : ""));

        Currency currency = currencyRepository.findById(account.getCurrencyId()).orElseThrow();
        AccountBalance balance = accountBalanceRepository.findById(account.getId()).orElseThrow();
        return toResponse(account, currency, balance);
    }

    @Transactional
    public AccountDtos.AccountResponse adminCloseAccount(UnitMeshPrincipal admin, String accountId, String reason) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));
        AccountDtos.AccountResponse resp = closeAccountCore(account, "ADMIN", admin.userId());
        if (reason != null && !reason.isBlank()) {
            auditService.record("ADMIN", admin.userId(), "ACCOUNT_CLOSED_BY_ADMIN", "ACCOUNT", account.getId(),
                    Map.of("reason", reason));
        }
        return resp;
    }

    private AccountDtos.AccountResponse closeAccountCore(Account account, String actorType, String actorId) {
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_CLOSED, "Account is already closed");
        }
        AccountBalance balance = accountBalanceRepository.lockByAccountId(account.getId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account balance not found"));
        if (balance.getAvailableBalance().compareTo(BigDecimal.ZERO) != 0) {
            throw new UnitMeshException(
                    ErrorCode.ACCOUNT_NON_ZERO_BALANCE,
                    "Account must have a zero balance before closing"
            );
        }
        account.setStatus(AccountStatus.CLOSED);
        account.setUpdatedAt(Instant.now());
        accountRepository.save(account);

        emitAccountUpdated(account, "CLOSED", null);
        auditService.record(actorType, actorId, "ACCOUNT_CLOSED", "ACCOUNT", account.getId(),
                Map.of("accountNumber", account.getAccountNumber()));

        Currency currency = currencyRepository.findById(account.getCurrencyId()).orElseThrow();
        return toResponse(account, currency, balance);
    }

    /**
     * Authorizes read/query access to an account; returns 404 ACCOUNT_NOT_FOUND on unauthorized access (no existence leak).
     */
    public Account requireAccessibleAccount(UnitMeshPrincipal principal, String accountId, String... allowedScopes) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));

        if (principal.isAdmin()) {
            return account;
        }
        if (principal.isProject()) {
            if (account.getAccountType() != AccountType.APPLICATION || !principal.projectId().equals(account.getProjectId())) {
                throw new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found");
            }
            checkAnyScope(principal, allowedScopes);
            return account;
        }
        if (!principal.userId().equals(account.getOwnerUserId())) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found");
        }
        if (principal.isDelegated()) {
            checkAnyScope(principal, allowedScopes);
        }
        return account;
    }

    public Account requireOwnedOrProjectAccount(UnitMeshPrincipal principal, String accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));

        if (principal.isProject()) {
            if (account.getAccountType() != AccountType.APPLICATION || !principal.projectId().equals(account.getProjectId())) {
                throw new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found");
            }
            return account;
        }
        if (!principal.userId().equals(account.getOwnerUserId())) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found");
        }
        return account;
    }

    public void assertAccountActive(Account account) {
        if (account.getStatus() == AccountStatus.FROZEN) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_FROZEN, "Account is frozen");
        }
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_CLOSED, "Account is closed");
        }
    }

    private void checkAnyScope(UnitMeshPrincipal principal, String... allowedScopes) {
        if (allowedScopes == null || allowedScopes.length == 0) {
            return;
        }
        for (String scope : allowedScopes) {
            if (principal.hasScope(scope)) {
                return;
            }
        }
        throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: " + String.join(" or ", allowedScopes));
    }

    private String generateUniqueAccountNumber() {
        for (int i = 0; i < 15; i++) {
            String candidate = accountNumberGenerator.generate();
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Failed to generate unique account number after retries");
    }

    private void emitAccountUpdated(Account account, String status, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("accountId", account.getId());
        payload.put("accountNumber", account.getAccountNumber());
        payload.put("ownerUserId", account.getOwnerUserId());
        payload.put("projectId", account.getProjectId());
        payload.put("status", status);
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason);
        }
        outboxService.enqueue("ACCOUNT", account.getId(), "account.updated", payload);
    }

    private Map<String, Currency> loadCurrenciesMap(List<Account> accounts) {
        Set<String> currencyIds = accounts.stream().map(Account::getCurrencyId).collect(Collectors.toSet());
        if (currencyIds.isEmpty()) return Map.of();
        return currencyRepository.findAllById(currencyIds).stream()
                .collect(Collectors.toMap(Currency::getId, Function.identity()));
    }

    private Map<String, AccountBalance> loadBalancesMap(List<Account> accounts) {
        List<String> accountIds = accounts.stream().map(Account::getId).toList();
        if (accountIds.isEmpty()) return Map.of();
        return accountBalanceRepository.findByAccountIdIn(accountIds).stream()
                .collect(Collectors.toMap(AccountBalance::getAccountId, Function.identity()));
    }

    public AccountDtos.AccountResponse toResponse(Account a, Currency c, AccountBalance b) {
        int dp = c != null ? c.getDecimalPlaces() : 2;
        BigDecimal bal = b != null ? b.getAvailableBalance() : BigDecimal.ZERO;
        long ver = b != null ? b.getVersion() : 0L;
        return new AccountDtos.AccountResponse(
                a.getId(),
                a.getAccountNumber(),
                a.getOwnerUserId(),
                a.getProjectId(),
                a.getCurrencyId(),
                c != null ? c.getCode() : null,
                c != null ? c.getSymbol() : null,
                dp,
                a.getAccountType().name(),
                a.getAccountName(),
                a.getStatus().name(),
                MoneyUtils.format(bal, dp),
                ver,
                a.getCreatedAt(),
                a.getUpdatedAt()
        );
    }
}
