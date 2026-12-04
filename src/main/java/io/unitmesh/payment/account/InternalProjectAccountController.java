package io.unitmesh.payment.account;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/internal/v1/project-accounts")
@SecurityRequirement(name = "internalServiceToken")
public class InternalProjectAccountController {

    private final AccountService accountService;

    public InternalProjectAccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AccountDtos.AccountResponse>> createProjectAccount(
            @Valid @RequestBody AccountDtos.InternalCreateProjectAccountRequest request) {
        AccountDtos.AccountResponse created = accountService.createProjectAccountInternal(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AccountDtos.AccountResponse>>> listProjectAccounts(
            @RequestParam String projectId) {
        return ResponseEntity.ok(ApiResponse.ok(accountService.listProjectAccountsInternal(projectId)));
    }
}
