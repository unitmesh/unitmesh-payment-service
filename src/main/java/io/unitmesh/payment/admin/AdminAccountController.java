package io.unitmesh.payment.admin;

import io.unitmesh.payment.account.AccountDtos;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/accounts")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAccountController {

    private final AccountService accountService;
    private final SecurityContextHelper securityContextHelper;

    public AdminAccountController(AccountService accountService, SecurityContextHelper securityContextHelper) {
        this.accountService = accountService;
        this.securityContextHelper = securityContextHelper;
    }

    public record ReasonRequest(String reason) {}

    @GetMapping
    public ResponseEntity<ApiResponse<List<AccountDtos.AccountResponse>>> listAccounts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(100, Math.max(1, size));
        Page<AccountDtos.AccountResponse> result = accountService.listAllAccountsAdmin(PageRequest.of(Math.max(0, page), safeSize));
        return ResponseEntity.ok(ApiResponse.paged(result));
    }

    @PostMapping("/{id}/freeze")
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> freeze(
            @PathVariable String id,
            @RequestBody(required = false) ReasonRequest body) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.adminFreezeAccount(admin, id, body != null ? body.reason() : null)));
    }

    @PostMapping("/{id}/unfreeze")
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> unfreeze(
            @PathVariable String id,
            @RequestBody(required = false) ReasonRequest body) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.adminUnfreezeAccount(admin, id, body != null ? body.reason() : null)));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> close(
            @PathVariable String id,
            @RequestBody(required = false) ReasonRequest body) {
        UnitMeshPrincipal admin = securityContextHelper.requireUserPrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.adminCloseAccount(admin, id, body != null ? body.reason() : null)));
    }
}
