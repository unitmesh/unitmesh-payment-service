package io.unitmesh.payment.transfer;

import io.unitmesh.payment.account.*;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.ledger.*;
import io.unitmesh.payment.outbox.OutboxService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.security.UserDirectoryService;
import io.unitmesh.payment.security.UserStatusCache;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

@Service
public class TransferService {

    private final AccountRepository accountRepository;
    private final AccountService accountService;
    private final CurrencyRepository currencyRepository;
    private final UserDirectoryService userDirectoryService;
    private final LedgerPostingService postingService;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public TransferService(
            AccountRepository accountRepository,
            AccountService accountService,
            CurrencyRepository currencyRepository,
            UserDirectoryService userDirectoryService,
            LedgerPostingService postingService,
            IdempotencyService idempotencyService,
            OutboxService outboxService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.accountRepository = accountRepository;
        this.accountService = accountService;
        this.currencyRepository = currencyRepository;
        this.userDirectoryService = userDirectoryService;
        this.postingService = postingService;
        this.idempotencyService = idempotencyService;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    public TransferDtos.TransferResponse transfer(UnitMeshPrincipal principal, TransferDtos.TransferRequest req, String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);

        if ((principal.isProject() || principal.isDelegated()) && !principal.hasScope("transfers:create")) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Missing required scope: transfers:create");
        }

        Account source = accountService.requireOwnedOrProjectAccount(principal, req.fromAccountId());
        accountService.assertAccountActive(source);
        securityContextHelper.checkOwnerNotSuspended(source.getOwnerUserId());

        Currency sourceCurrency = currencyRepository.findById(source.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        if (!sourceCurrency.isTransfersEnabled()) {
            throw new UnitMeshException(ErrorCode.CURRENCY_TRANSFERS_DISABLED, "Transfers are disabled for currency: " + sourceCurrency.getCode());
        }
        if (req.currency() != null && !req.currency().isBlank()
                && !sourceCurrency.getCode().equalsIgnoreCase(req.currency().trim())) {
            throw new UnitMeshException(
                    ErrorCode.CURRENCY_MISMATCH,
                    "Requested currency " + req.currency() + " does not match source account currency " + sourceCurrency.getCode()
            );
        }

        Account destination = resolveRecipient(req, sourceCurrency);

        if (source.getId().equals(destination.getId())) {
            throw new UnitMeshException(ErrorCode.SAME_ACCOUNT_TRANSFER, "Source and destination accounts cannot be the same");
        }
        if (!source.getCurrencyId().equals(destination.getCurrencyId())) {
            throw new UnitMeshException(ErrorCode.CURRENCY_MISMATCH, "Source and destination accounts must have the same currency");
        }
        accountService.assertAccountActive(destination);
        securityContextHelper.checkOwnerNotSuspended(destination.getOwnerUserId());

        BigDecimal amount = MoneyUtils.parseAndValidatePositive(req.amount(), sourceCurrency.getDecimalPlaces(), sourceCurrency.getCode());
        String requestHash = idempotencyService.hashPayload(req);

        List<PostingLine> lines = List.of(
                PostingLine.userDebit(source.getId(), sourceCurrency.getId(), amount),
                PostingLine.userCredit(destination.getId(), sourceCurrency.getId(), amount)
        );

        PostingCommand.OutboxEventSpec outboxSpec = new PostingCommand.OutboxEventSpec(
                "TRANSACTION",
                "transfer.completed",
                outcome -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("transactionId", outcome.transaction().getId());
                    p.put("reference", outcome.transaction().getReference());
                    p.put("fromAccountId", source.getId());
                    p.put("fromAccountNumber", source.getAccountNumber());
                    p.put("toAccountId", destination.getId());
                    p.put("toAccountNumber", destination.getAccountNumber());
                    p.put("fromOwnerUserId", source.getOwnerUserId());
                    p.put("toOwnerUserId", destination.getOwnerUserId());
                    p.put("fromProjectId", source.getProjectId());
                    p.put("toProjectId", destination.getProjectId());
                    p.put("currency", sourceCurrency.getCode());
                    p.put("amount", MoneyUtils.format(amount, sourceCurrency.getDecimalPlaces()));
                    p.put("description", req.description());
                    p.put("postedAt", outcome.transaction().getPostedAt().toString());
                    return p;
                }
        );

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("fromAccountNumber", source.getAccountNumber());
        metadata.put("toAccountNumber", destination.getAccountNumber());

        PostingCommand command = new PostingCommand(
                TransactionType.TRANSFER,
                principal.principalType(),
                principal.principalId(),
                "POST:/api/v1/transfers",
                idempotencyKey,
                requestHash,
                principal.isProject() ? source.getOwnerUserId() : principal.userId(),
                principal.projectId(),
                sourceCurrency.getId(),
                req.description(),
                metadata,
                null,
                null, null, null, null, null, null, null,
                lines,
                null,
                List.of(outboxSpec),
                outcome -> new TransferDtos.TransferResponse(
                        outcome.transaction().getId(),
                        outcome.transaction().getReference(),
                        source.getId(),
                        source.getAccountNumber(),
                        destination.getAccountNumber(),
                        sourceCurrency.getCode(),
                        MoneyUtils.format(amount, sourceCurrency.getDecimalPlaces()),
                        MoneyUtils.format(outcome.postBalancesByAccountId().get(source.getId()), sourceCurrency.getDecimalPlaces()),
                        outcome.transaction().getStatus().name(),
                        req.description(),
                        outcome.transaction().getPostedAt()
                )
        );

        try {
            TransferDtos.TransferResponse response = postingService.post(command, TransferDtos.TransferResponse.class);
            auditService.record(principal.principalType(), principal.principalId(), "TRANSFER_COMPLETED", "ACCOUNT", source.getId(),
                    Map.of("reference", response.reference(), "toAccountNumber", destination.getAccountNumber(),
                            "currency", sourceCurrency.getCode(), "amount", response.amount()));
            return response;
        } catch (UnitMeshException ex) {
            if (ex.getErrorCode() == ErrorCode.INSUFFICIENT_BALANCE) {
                emitTransferFailed(source, destination, sourceCurrency, amount, ex.getErrorCode().name(), ex.getMessage());
            }
            throw ex;
        }
    }

    private Account resolveRecipient(TransferDtos.TransferRequest req, Currency sourceCurrency) {
        if (req.toAccountNumber() != null && !req.toAccountNumber().isBlank()) {
            return accountRepository.findByAccountNumber(req.toAccountNumber().trim())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.RECIPIENT_NOT_FOUND, "Recipient account not found"));
        }

        String recipientUserId = null;
        if (req.toUsername() != null && !req.toUsername().isBlank()) {
            UserStatusCache user = userDirectoryService.resolveByUsername(req.toUsername().trim())
                    .orElseThrow(() -> new UnitMeshException(ErrorCode.RECIPIENT_NOT_FOUND, "Recipient username not found"));
            recipientUserId = user.getUserId();
        } else if (req.toUserId() != null && !req.toUserId().isBlank()) {
            recipientUserId = req.toUserId().trim();
        } else {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Either toAccountNumber or toUsername must be specified");
        }

        List<Account> matching = accountRepository.findByOwnerUserIdAndCurrencyIdAndStatus(
                recipientUserId, sourceCurrency.getId(), AccountStatus.ACTIVE);

        if (matching.isEmpty()) {
            throw new UnitMeshException(
                    ErrorCode.RECIPIENT_NOT_FOUND,
                    "Recipient has no active " + sourceCurrency.getCode() + " account"
            );
        }
        if (matching.size() > 1) {
            List<TransferDtos.RecipientOption> options = matching.stream()
                    .map(a -> new TransferDtos.RecipientOption(
                            a.getAccountNumber(),
                            sourceCurrency.getCode(),
                            a.getAccountName()
                    ))
                    .toList();
            throw new UnitMeshException(
                    ErrorCode.AMBIGUOUS_RECIPIENT,
                    "Recipient owns multiple active " + sourceCurrency.getCode() + " accounts; specify toAccountNumber",
                    Map.of("options", options)
            );
        }
        return matching.getFirst();
    }

    private void emitTransferFailed(Account source, Account dest, Currency currency, BigDecimal amount, String code, String reason) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("fromAccountId", source.getId());
            payload.put("fromAccountNumber", source.getAccountNumber());
            payload.put("toAccountNumber", dest.getAccountNumber());
            payload.put("fromProjectId", source.getProjectId());
            payload.put("currency", currency.getCode());
            payload.put("amount", MoneyUtils.format(amount, currency.getDecimalPlaces()));
            payload.put("errorCode", code);
            payload.put("reason", reason);
            outboxService.enqueueIndependent("TRANSFER", source.getId(), "transfer.failed", payload);
        } catch (Exception ignored) {
            // Never mask original business error
        }
    }
}
