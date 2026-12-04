package io.unitmesh.payment.security;

import java.util.Set;

/**
 * Authenticated principal derived strictly from validated Identity or Platform JWTs.
 */
public record UnitMeshPrincipal(
        TokenType tokenType,
        String userId,
        String username,
        String email,
        String projectId,
        String ownerUserId,
        String keyPrefix,
        String clientId,
        Set<String> roles,
        Set<String> scopes,
        boolean emailVerified,
        String status
) {
    public enum TokenType {
        USER,
        DELEGATED,
        PROJECT
    }

    public String principalType() {
        return tokenType == TokenType.PROJECT ? "PROJECT" : "USER";
    }

    public String principalId() {
        return tokenType == TokenType.PROJECT ? projectId : userId;
    }

    public boolean isAdmin() {
        return tokenType == TokenType.USER && roles != null && roles.contains("ADMIN");
    }

    public boolean isProject() {
        return tokenType == TokenType.PROJECT;
    }

    public boolean isDelegated() {
        return tokenType == TokenType.DELEGATED;
    }

    public boolean hasScope(String scope) {
        return scopes != null && scopes.contains(scope);
    }
}
