package io.unitmesh.payment.burn;

import io.unitmesh.payment.account.Account;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.currency.CurrencyType;
import io.unitmesh.payment.ledger.*;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.config.PaymentProperties;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
public class BurnService {

    private final AccountService accountService;
    private final CurrencyRepository currencyRepository;
    private final LedgerPostingService postingService;
    private final IdempotencyService idempotencyService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;
    private final PaymentProperties properties;

    public BurnService(
            AccountService accountService,
            CurrencyRepository currencyRepository,
            LedgerPostingService postingService,
            IdempotencyService idempotencyService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper,
            PaymentProperties properties) {
        this.accountService = accountService;
        this.currencyRepository = currencyRepository;
        this.postingService = postingService;
        this.idempotencyService = idempotencyService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
        this.properties = properties;
    }

    public BurnDtos.BurnResponse burn(UnitMeshPrincipal principal, BurnDtos.BurnRequest req, String idempotencyKey) {
        idempotencyService.requireIdempotencyKey(idempotencyKey);
        securityContextHelper.requireActiveVerifiedForMoneyMutation(principal);
        if (principal.isProject()) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Project tokens cannot burn currency");
        }

        Account account = accountService.requireOwnedOrProjectAccount(principal, req.accountId());
        accountService.assertAccountActive(account);

        Currency currency = currencyRepository.findById(account.getCurrencyId())
                .orElseThrow(() -> new UnitMeshException(ErrorCode.CURRENCY_NOT_FOUND, "Currency not found"));

        if (currency.getCurrencyType() == CurrencyType.CUSTOM) {
            if (!principal.isAdmin() && !principal.userId().equals(currency.getOwnerUserId())) {
                throw new UnitMeshException(ErrorCode.FORBIDDEN, "Only the custom currency owner can burn units");
            }
        } else if (!principal.isAdmin() && !properties.getBurn().isSystemCurrencyEnabled()) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "Burning system currencies is disabled by policy");
        }

        BigDecimal amount = MoneyUtils.parseAndValidatePositive(req.amount(), currency.getDecimalPlaces(), currency.getCode());
        String requestHash = idempotencyService.hashPayload(req);

        List<PostingLine> lines = List.of(
                PostingLine.userDebit(account.getId(), currency.getId(), amount),
                PostingLine.systemCredit(SystemAccountType.ISSUANCE, currency.getId(), amount)
        );

        PostingCommand command = new PostingCommand(
                TransactionType.BURN,
                principal.principalType(),
                principal.principalId(),
                "POST:/api/v1/burn",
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
                null,
                List.of(),
                outcome -> new BurnDtos.BurnResponse(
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

        BurnDtos.BurnResponse response = postingService.post(command, BurnDtos.BurnResponse.class);

        auditService.record("USER", principal.userId(), "BALANCE_BURNED", "ACCOUNT", account.getId(),
                Map.of("reference", response.reference(), "currency", currency.getCode(), "amount", response.amount()));

        return response;
    }
}
