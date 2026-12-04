package io.unitmesh.payment.admin;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountRepository;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.ledger.*;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class AdminLedgerService {

    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final AccountRepository accountRepository;
    private final CurrencyRepository currencyRepository;
    private final LedgerPostingService postingService;
    private final IdempotencyService idempotencyService;
    private final AuditService auditService;

    public AdminLedgerService(
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            LedgerAccountRepository ledgerAccountRepository,
            AccountRepository accountRepository,
            CurrencyRepository currencyRepository,
            LedgerPostingService postingService,
            IdempotencyService idempotencyService,
            AuditService auditService) {
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.accountRepository = accountRepository;
        this.currencyRepository = currencyRepository;
        this.postingService = postingService;
        this.idempotencyService = idempotencyService;
        this.auditService = auditService;
    }

    public record ReverseRequest(
            @NotBlank @Size(max = 512) String reason
    ) {}

    public record AdjustmentRequest(
            @NotBlank String accountId,
            @NotBlank String direction,   // CREDIT or DEBIT
            @NotBlank String amount,
            @NotBlank @Size(max = 512) String reason
    ) {}

    public record AdminPostingResponse(
            String transactionId,
            String reference,
            String transactionType,
            String status,
            String originalTransactionId,
            String reason,
            Instant postedAt
    ) {}

    public AdminPostingResponse reverseTransaction(
            UnitMeshPrincipal admin,
            String transactionId,
            ReverseRequest req,
            String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        if (req.reason() == null || req.reason().isBlank()) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Reason is required for ledger reversal");
        }

        LedgerTransaction original = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Transaction not found"));

        if (original.getStatus() == TransactionStatus.REVERSED) {
            throw new UnitMeshException(ErrorCode.TRANSACTION_ALREADY_REVERSED, "Transaction has already been reversed");
        }
        if (original.getStatus() != TransactionStatus.POSTED) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Only POSTED transactions can be reversed");
        }
        if (original.getTransactionType() == TransactionType.REVERSAL) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Cannot reverse a REVERSAL transaction");
        }

        List<LedgerEntry> originalEntries = entryRepository.findByTransactionIdOrderByCreatedAtAsc(original.getId());
        if (originalEntries.isEmpty()) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Original transaction has no ledger entries");
        }

        Set<String> laIds = new HashSet<>();
        for (LedgerEntry e : originalEntries) {
            laIds.add(e.getLedgerAccountId());
        }
        Map<String, LedgerAccount> laMap = new HashMap<>();
        ledgerAccountRepository.findAllById(laIds).forEach(la -> laMap.put(la.getId(), la));

        Map<String, Currency> currencyMap = new HashMap<>();
        currencyRepository.findAll().forEach(c -> currencyMap.put(c.getId(), c));

        // Exact inverse entries of the original transaction
        List<PostingLine> inverseLines = new ArrayList<>(originalEntries.size());
        for (LedgerEntry entry : originalEntries) {
            LedgerAccount la = laMap.get(entry.getLedgerAccountId());
            if (la == null) {
                throw new IllegalStateException("Missing ledger account " + entry.getLedgerAccountId());
            }
            Currency c = currencyMap.get(entry.getCurrencyId());
            int dp = c != null ? c.getDecimalPlaces() : 2;
            BigDecimal amount = entry.getAmount().setScale(dp);
            EntryType inverseType = entry.getEntryType().inverse();

            if (la.isSystemAccount()) {
                inverseLines.add(new PostingLine(null, la.getSystemAccountType(), entry.getCurrencyId(), inverseType, amount));
            } else {
                inverseLines.add(new PostingLine(la.getAccountId(), null, entry.getCurrencyId(), inverseType, amount));
            }
        }

        String requestHash = idempotencyService.hashPayload(Map.of("transactionId", transactionId, "reason", req.reason()));

        Runnable underLockValidator = () -> {
            LedgerTransaction fresh = transactionRepository.findById(original.getId())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.TRANSACTION_NOT_FOUND, "Transaction not found"));
            if (fresh.getStatus() == TransactionStatus.REVERSED
                    || transactionRepository.existsByOriginalTransactionIdAndTransactionTypeAndStatus(
                    original.getId(), TransactionType.REVERSAL, TransactionStatus.POSTED)) {
                throw new UnitMeshException(ErrorCode.TRANSACTION_ALREADY_REVERSED, "Transaction has already been reversed");
            }
        };

        PostingCommand command = new PostingCommand(
                TransactionType.REVERSAL,
                "ADMIN",
                admin.userId(),
                "POST:/api/v1/admin/ledger/transactions/" + transactionId + "/reverse",
                idempotencyKey,
                requestHash,
                admin.userId(),
                null,
                original.getCurrencyId(),
                "Reversal of " + original.getReference() + ": " + req.reason().trim(),
                Map.of("reason", req.reason().trim(), "originalReference", original.getReference()),
                original.getId(),
                null, null, null, null, null, null, null,
                inverseLines,
                underLockValidator,
                List.of(),
                outcome -> new AdminPostingResponse(
                        outcome.transaction().getId(),
                        outcome.transaction().getReference(),
                        TransactionType.REVERSAL.name(),
                        outcome.transaction().getStatus().name(),
                        original.getId(),
                        req.reason().trim(),
                        outcome.transaction().getPostedAt()
                )
        );

        AdminPostingResponse response = postingService.post(command, AdminPostingResponse.class);

        auditService.record("ADMIN", admin.userId(), "LEDGER_TRANSACTION_REVERSED", "TRANSACTION", original.getId(),
                Map.of("reversalReference", response.reference(), "reason", req.reason().trim()));

        return response;
    }

    public AdminPostingResponse postAdjustment(
            UnitMeshPrincipal admin,
            AdjustmentRequest req,
            String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        if (req.reason() == null || req.reason().isBlank()) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Reason is required for ledger adjustment");
        }

        Account account = accountRepository.findById(req.accountId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found"));
        Currency currency = currencyRepository.findById(account.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        EntryType userDirection;
        try {
            userDirection = EntryType.valueOf(req.direction().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "direction must be CREDIT or DEBIT");
        }

        BigDecimal amount = MoneyUtils.parseAndValidatePositive(req.amount(), currency.getDecimalPlaces(), currency.getCode());
        String requestHash = idempotencyService.hashPayload(req);

        List<PostingLine> lines = userDirection == EntryType.CREDIT
                ? List.of(
                        PostingLine.systemDebit(SystemAccountType.ADJUSTMENT, currency.getId(), amount),
                        PostingLine.userCredit(account.getId(), currency.getId(), amount))
                : List.of(
                        PostingLine.userDebit(account.getId(), currency.getId(), amount),
                        PostingLine.systemCredit(SystemAccountType.ADJUSTMENT, currency.getId(), amount));

        PostingCommand command = new PostingCommand(
                TransactionType.ADJUSTMENT,
                "ADMIN",
                admin.userId(),
                "POST:/api/v1/admin/ledger/adjustments",
                idempotencyKey,
                requestHash,
                admin.userId(),
                null,
                currency.getId(),
                req.reason().trim(),
                Map.of("reason", req.reason().trim(), "direction", userDirection.name(), "accountNumber", account.getAccountNumber()),
                null,
                null, null, null, null, null, null, null,
                lines,
                null,
                List.of(),
                outcome -> new AdminPostingResponse(
                        outcome.transaction().getId(),
                        outcome.transaction().getReference(),
                        TransactionType.ADJUSTMENT.name(),
                        outcome.transaction().getStatus().name(),
                        null,
                        req.reason().trim(),
                        outcome.transaction().getPostedAt()
                )
        );

        AdminPostingResponse response = postingService.post(command, AdminPostingResponse.class);

        auditService.record("ADMIN", admin.userId(), "LEDGER_ADJUSTMENT_POSTED", "ACCOUNT", account.getId(),
                Map.of("reference", response.reference(), "direction", userDirection.name(),
                        "currency", currency.getCode(), "amount", MoneyUtils.format(amount, currency.getDecimalPlaces()),
                        "reason", req.reason().trim()));

        return response;
    }
}
