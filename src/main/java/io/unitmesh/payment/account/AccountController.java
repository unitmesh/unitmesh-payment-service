package io.unitmesh.payment.account;

import io.unitmesh.payment.security.SecurityContextHelper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;
    private final SecurityContextHelper securityContextHelper;

    public AccountController(AccountService accountService, SecurityContextHelper securityContextHelper) {
        this.accountService = accountService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> createAccount(
            @Valid @RequestBody AccountDtos.CreateAccountRequest request) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        AccountDtos.AccountResponse created = accountService.createAccount(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AccountDtos.AccountResponse>>> listAccounts(
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.listAccounts(principal, currency, status, type)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> getAccount(@PathVariable String id) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.getAccountDetail(principal, id)));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> closeAccount(@PathVariable String id) {
        UnitMeshPrincipal principal = securityContextHelper.requirePrincipal();
        return ResponseEntity.ok(ApiResponse.ok(accountService.closeAccountByOwner(principal, id)));
    }
}
