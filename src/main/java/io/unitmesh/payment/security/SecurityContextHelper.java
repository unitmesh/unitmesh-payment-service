package io.unitmesh.payment.security;

import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SecurityContextHelper {

    private final UserDirectoryService userDirectoryService;

    public SecurityContextHelper(UserDirectoryService userDirectoryService) {
        this.userDirectoryService = userDirectoryService;
    }

    public UnitMeshPrincipal requirePrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UnitMeshPrincipal principal)) {
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Authentication required");
        }
        return principal;
    }

    public UnitMeshPrincipal requireUserPrincipal() {
        UnitMeshPrincipal principal = requirePrincipal();
        if (principal.isProject()) {
            throw new UnitMeshException(ErrorCode.FORBIDDEN, "This endpoint requires a user principal");
        }
        return principal;
    }

    /**
     * Verifies acting principal is allowed to perform money mutations:
     * - USER / DELEGATED: must be emailVerified and NOT SUSPENDED (checked against both JWT claims and local user_status_cache).
     * - PROJECT: owner must not be SUSPENDED in local cache.
     */
    public void requireActiveVerifiedForMoneyMutation(UnitMeshPrincipal principal) {
        if (principal.isProject()) {
            if (principal.ownerUserId() != null && userDirectoryService.isUserSuspended(principal.ownerUserId())) {
                throw new UnitMeshException(ErrorCode.ACCOUNT_OWNER_SUSPENDED, "Project owner account is suspended");
            }
            return;
        }

        // Check local projection first (handles real-time suspensions pushed by Identity)
        Optional<UserStatusCache> cached = userDirectoryService.findByUserId(principal.userId());
        if (cached.isPresent()) {
            UserStatusCache u = cached.get();
            if ("SUSPENDED".equalsIgnoreCase(u.getStatus())) {
                throw new UnitMeshException(ErrorCode.ACCOUNT_OWNER_SUSPENDED, "User account is suspended");
            }
            if (!u.isEmailVerified() || "PENDING_VERIFICATION".equalsIgnoreCase(u.getStatus())) {
                throw new UnitMeshException(ErrorCode.EMAIL_NOT_VERIFIED, "Email verification is required for money operations");
            }
            return;
        }

        // Fall back to verified JWT claims when user is not yet in local status cache
        if ("SUSPENDED".equalsIgnoreCase(principal.status())) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_OWNER_SUSPENDED, "User account is suspended");
        }
        if (!principal.emailVerified() || "PENDING_VERIFICATION".equalsIgnoreCase(principal.status())) {
            throw new UnitMeshException(ErrorCode.EMAIL_NOT_VERIFIED, "Email verification is required for money operations");
        }
    }

    public void checkOwnerNotSuspended(String ownerUserId) {
        if (ownerUserId != null && userDirectoryService.isUserSuspended(ownerUserId)) {
            throw new UnitMeshException(ErrorCode.ACCOUNT_OWNER_SUSPENDED, "Account owner is suspended");
        }
    }
}
