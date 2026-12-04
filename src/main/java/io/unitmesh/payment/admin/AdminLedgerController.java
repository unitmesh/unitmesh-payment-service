package io.unitmesh.payment.admin;

import io.unitmesh.payment.audit.AuditService;
import io.unitmesh.payment.ledger.LedgerProjectionService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import io.unitmesh.payment.transaction.TransactionDtos;
import io.unitmesh.payment.transaction.TransactionQueryService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/ledger")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLedgerController {

    private final TransactionQueryService queryService;
    private final AdminLedgerService adminLedgerService;
    private final LedgerProjectionService projectionService;
    private final AuditService auditService;
    private final SecurityContextHelper securityContextHelper;

    public AdminLedgerController(
            TransactionQueryService queryService,
            AdminLedgerService adminLedgerService,
            LedgerProjectionService projectionService,
            AuditService auditService,
            SecurityContextHelper securityContextHelper) {
        this.queryService = queryService;
        this.adminLedgerService = adminLedgerService;
        this.projectionService = projectionService;
        this.auditService = auditService;
        this.securityContextHelper = securityContextHelper;
    }

    public record RebuildProjectionsRequest(boolean repair, String reason) {}

    @GetMapping("/transactions")
    public ResponseEntity<ApiResponse<List<TransactionDtos.TransactionResponse>>> listTransactions(
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        auditService.record("ADMIN", admin.userId(), "ADMIN_LEDGER_TRANSACTIONS_VIEWED", "LEDGER", null,
                Map.of("page", page, "size", size));
        Page<TransactionDtos.TransactionResponse> result = queryService.listAllTransactionsAdmin(
                from, to, currency, type, status, page, size, sort);
        return ResponseEntity.ok(ApiResponse.paged(result));
    }

    @GetMapping("/transactions/{id}/entries")
    public ResponseEntity<ApiResponse<TransactionDtos.TransactionWithEntriesResponse>> getEntries(@PathVariable String id) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        auditService.record("ADMIN", admin.userId(), "ADMIN_LEDGER_ENTRIES_VIEWED", "TRANSACTION", id, Map.of());
        return ResponseEntity.ok(ApiResponse.ok(queryService.getTransactionEntriesAdmin(id)));
    }

    @PostMapping("/transactions/{id}/reverse")
    public ResponseEntity<ApiResponse<AdminLedgerService.AdminPostingResponse>> reverseTransaction(
            @PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminLedgerService.ReverseRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(adminLedgerService.reverseTransaction(admin, id, request, idempotencyKey)));
    }

    @PostMapping("/adjustments")
    public ResponseEntity<ApiResponse<AdminLedgerService.AdminPostingResponse>> postAdjustment(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminLedgerService.AdjustmentRequest request) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(adminLedgerService.postAdjustment(admin, request, idempotencyKey)));
    }

    @PostMapping("/rebuild-projections")
    public ResponseEntity<ApiResponse<LedgerProjectionService.RebuildReport>> rebuildProjections(
            @RequestParam(defaultValue = "false") boolean repair,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) RebuildProjectionsRequest body) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        boolean effectiveRepair = repair || (body != null && body.repair());
        String effectiveReason = (body != null && body.reason() != null && !body.reason().isBlank()) ? body.reason() : reason;
        return ResponseEntity.ok(ApiResponse.ok(projectionService.verifyAndOptionallyRepair(effectiveRepair, effectiveReason, admin.userId())));
    }
}
