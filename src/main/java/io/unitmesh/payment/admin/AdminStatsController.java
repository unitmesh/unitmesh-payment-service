package io.unitmesh.payment.admin;

import io.unitmesh.payment.account.AccountRepository;
import io.unitmesh.payment.account.AccountStatus;
import io.unitmesh.payment.audit.PaymentAuditLog;
import io.unitmesh.payment.audit.PaymentAuditLogRepository;
import io.unitmesh.payment.currency.Currency;
import io.unitmesh.payment.currency.CurrencyRepository;
import io.unitmesh.payment.ledger.LedgerTransactionRepository;
import io.unitmesh.payment.outbox.PaymentOutboxEventRepository;
import io.unitmesh.payment.shared.api.ApiResponse;
import io.unitmesh.payment.shared.money.MoneyUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminStatsController {

    private final AccountRepository accountRepository;
    private final CurrencyRepository currencyRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final PaymentAuditLogRepository auditLogRepository;
    private final PaymentOutboxEventRepository outboxEventRepository;

    public AdminStatsController(
            AccountRepository accountRepository,
            CurrencyRepository currencyRepository,
            LedgerTransactionRepository transactionRepository,
            PaymentAuditLogRepository auditLogRepository,
            PaymentOutboxEventRepository outboxEventRepository) {
        this.accountRepository = accountRepository;
        this.currencyRepository = currencyRepository;
        this.transactionRepository = transactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.outboxEventRepository = outboxEventRepository;
    }

    public record CurrencyStat(
            String currencyCode,
            String currencyType,
            long transactionCount,
            String totalVolume,
            String netIssuedSupply
    ) {}

    public record PaymentStatsResponse(
            long totalAccounts,
            long activeAccounts,
            long frozenAccounts,
            long closedAccounts,
            long totalCurrencies,
            long totalTransactions,
            long pendingOutboxEvents,
            List<CurrencyStat> currencyStats
    ) {}

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<PaymentStatsResponse>> getStats() {
        List<Currency> currencies = currencyRepository.findAllByOrderByCodeAsc();
        Map<String, Currency> byId = currencies.stream().collect(Collectors.toMap(Currency::getId, Function.identity()));

        Map<String, Long> txCountByCurrency = new HashMap<>();
        Map<String, BigDecimal> volumeByCurrency = new HashMap<>();
        for (Object[] row : transactionRepository.summarizeVolumeByCurrency()) {
            String currencyId = (String) row[0];
            long count = ((Number) row[1]).longValue();
            BigDecimal vol = row[2] instanceof BigDecimal bd ? bd : new BigDecimal(row[2].toString());
            txCountByCurrency.put(currencyId, count);
            volumeByCurrency.put(currencyId, vol);
        }

        List<CurrencyStat> stats = new ArrayList<>();
        for (Currency c : currencies) {
            BigDecimal netSupply = transactionRepository.computeNetIssuedSupply(c.getId());
            BigDecimal vol = volumeByCurrency.getOrDefault(c.getId(), BigDecimal.ZERO);
            stats.add(new CurrencyStat(
                    c.getCode(),
                    c.getCurrencyType().name(),
                    txCountByCurrency.getOrDefault(c.getId(), 0L),
                    MoneyUtils.format(vol, c.getDecimalPlaces()),
                    MoneyUtils.format(netSupply, c.getDecimalPlaces())
            ));
        }

        PaymentStatsResponse response = new PaymentStatsResponse(
                accountRepository.count(),
                accountRepository.countByStatus(AccountStatus.ACTIVE),
                accountRepository.countByStatus(AccountStatus.FROZEN),
                accountRepository.countByStatus(AccountStatus.CLOSED),
                byId.size(),
                transactionRepository.count(),
                outboxEventRepository.countByStatus("PENDING"),
                stats
        );
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @GetMapping({"/audit-logs", "/payment/audit-logs"})
    public ResponseEntity<ApiResponse<List<PaymentAuditLog>>> listAuditLogs(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actorId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(100, Math.max(1, size));
        PageRequest pageable = PageRequest.of(Math.max(0, page), safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<PaymentAuditLog> result;
        if (action != null && !action.isBlank()) {
            result = auditLogRepository.findByActionContainingIgnoreCase(action.trim(), pageable);
        } else if (actorId != null && !actorId.isBlank()) {
            result = auditLogRepository.findByActorId(actorId.trim(), pageable);
        } else {
            result = auditLogRepository.findAll(pageable);
        }
        return ResponseEntity.ok(ApiResponse.paged(result));
    }
}
