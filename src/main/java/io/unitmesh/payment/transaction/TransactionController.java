package io.unitmesh.payment.transaction;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class TransactionController {

    private final TransactionQueryService queryService;
    private final SecurityContextHelper securityContextHelper;

    public TransactionController(TransactionQueryService queryService, SecurityContextHelper securityContextHelper) {
        this.queryService = queryService;
        this.securityContextHelper = securityContextHelper;
    }

    @GetMapping("/transactions")
    public ResponseEntity<ApiResponse<List<TransactionDtos.TransactionResponse>>> listTransactions(
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        Page<TransactionDtos.TransactionResponse> result = queryService.listTransactions(
                principal, from, to, currency, type, status, direction, page, size, sort);
        return ResponseEntity.ok(ApiResponse.paged(result));
    }

    @GetMapping("/transactions/{reference}")
    public ResponseEntity<ApiResponse<TransactionDtos.TransactionResponse>> getTransaction(
            @PathVariable String reference) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(queryService.getTransactionByReference(principal, reference)));
    }

    @GetMapping("/accounts/{id}/transactions")
    public ResponseEntity<ApiResponse<List<TransactionDtos.TransactionResponse>>> listAccountTransactions(
            @PathVariable String id,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        Page<TransactionDtos.TransactionResponse> result = queryService.listAccountTransactions(
                principal, id, from, to, type, status, direction, page, size, sort);
        return ResponseEntity.ok(ApiResponse.paged(result));
    }
}
