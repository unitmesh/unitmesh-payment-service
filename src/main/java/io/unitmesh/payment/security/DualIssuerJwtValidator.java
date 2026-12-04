package io.unitmesh.payment.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.unitmesh.payment.shared.config.PaymentProperties;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local dual-issuer RS256 JWT validator supporting BOTH Identity Service JWKS
 * (USER / DELEGATED tokens) and Platform Service JWKS (PROJECT tokens),
 * with local JWKS caching and transparent refresh on key rotation (unknown kid).
 */
@Component
public class DualIssuerJwtValidator {

    private static final Logger log = LoggerFactory.getLogger(DualIssuerJwtValidator.class);

    private final PaymentProperties properties;
    private final HttpClient httpClient;
    private final ConcurrentHashMap<String, CachedJwkSet> jwkCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, JWKSet> staticOverrides = new ConcurrentHashMap<>();

    public DualIssuerJwtValidator(PaymentProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /**
     * Allows tests (or static key configuration) to register local JWK sets for an issuer without network calls.
     */
    public void registerStaticJwkSet(String issuer, JWKSet jwkSet) {
        staticOverrides.put(issuer, jwkSet);
    }

    public void clearStaticJwkSets() {
        staticOverrides.clear();
    }

    public UnitMeshPrincipal validate(String token) {
        if (token == null || token.isBlank()) {
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Missing bearer token");
        }
        // Reject raw API keys explicitly (never accepted by Payment Service)
        if (token.startsWith("um_live_") || token.startsWith("um_test_") || !token.contains(".")) {
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Raw API keys are not accepted; exchange for a scoped Project JWT at Platform Service");
        }

        try {
            SignedJWT signedJWT = SignedJWT.parse(token);
            JWSHeader header = signedJWT.getHeader();
            if (!JWSAlgorithm.RS256.equals(header.getAlgorithm())) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Unsupported JWT algorithm");
            }

            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();
            String issuer = claims.getIssuer();
            if (issuer == null || issuer.isBlank()) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Missing JWT issuer");
            }

            boolean isIdentity = issuer.equals(properties.getJwt().getIdentityIssuer());
            boolean isPlatform = issuer.equals(properties.getJwt().getPlatformIssuer());
            if (!isIdentity && !isPlatform) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Untrusted JWT issuer");
            }

            String jwksUrl = isIdentity
                    ? properties.getJwt().getIdentityJwksUrl()
                    : properties.getJwt().getPlatformJwksUrl();

            RSAKey rsaKey = resolveRsaKey(issuer, jwksUrl, header.getKeyID());
            if (rsaKey == null) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Unable to locate signing key for token");
            }

            JWSVerifier verifier = new RSASSAVerifier(rsaKey.toRSAPublicKey());
            if (!signedJWT.verify(verifier)) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Invalid JWT signature");
            }

            Date expirationTime = claims.getExpirationTime();
            if (expirationTime == null || expirationTime.toInstant().isBefore(Instant.now().minusSeconds(30))) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "JWT token has expired");
            }

            Date notBefore = claims.getNotBeforeTime();
            if (notBefore != null && notBefore.toInstant().isAfter(Instant.now().plusSeconds(30))) {
                throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "JWT token is not yet valid");
            }

            return isIdentity ? toIdentityPrincipal(claims) : toPlatformPrincipal(claims);
        } catch (UnitMeshException ex) {
            throw ex;
        } catch (Exception ex) {
            log.debug("JWT validation failed: {}", ex.getMessage());
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Invalid authentication token");
        }
    }

    private RSAKey resolveRsaKey(String issuer, String jwksUrl, String kid) {
        JWKSet override = staticOverrides.get(issuer);
        if (override != null) {
            return findRsaKey(override, kid);
        }

        CachedJwkSet cached = jwkCache.get(issuer);
        long ttl = properties.getJwt().getJwksCacheTtlSeconds();
        if (cached != null && !cached.isExpired(ttl)) {
            RSAKey key = findRsaKey(cached.jwkSet(), kid);
            if (key != null) {
                return key;
            }
            // Key rotation support: unknown kid triggers immediate refresh
            log.info("Unknown kid={} for issuer={}, refreshing JWKS from {}", kid, issuer, jwksUrl);
        }

        JWKSet refreshed = fetchJwks(jwksUrl);
        if (refreshed != null) {
            jwkCache.put(issuer, new CachedJwkSet(refreshed, Instant.now()));
            return findRsaKey(refreshed, kid);
        }
        return cached != null ? findRsaKey(cached.jwkSet(), kid) : null;
    }

    private RSAKey findRsaKey(JWKSet jwkSet, String kid) {
        if (jwkSet == null) {
            return null;
        }
        if (kid != null && !kid.isBlank()) {
            JWK key = jwkSet.getKeyByKeyId(kid);
            if (key instanceof RSAKey rsaKey) {
                return rsaKey;
            }
            return null;
        }
        for (JWK key : jwkSet.getKeys()) {
            if (key instanceof RSAKey rsaKey) {
                return rsaKey;
            }
        }
        return null;
    }

    private JWKSet fetchJwks(String jwksUrl) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(jwksUrl))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return JWKSet.parse(response.body());
            }
            log.warn("Failed to fetch JWKS from {}: HTTP {}", jwksUrl, response.statusCode());
        } catch (Exception ex) {
            log.warn("Failed to fetch JWKS from {}: {}", jwksUrl, ex.getMessage());
        }
        return null;
    }

    private UnitMeshPrincipal toIdentityPrincipal(JWTClaimsSet claims) {
        String sub = claims.getSubject();
        if (sub == null || sub.isBlank()) {
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Missing subject claim");
        }
        String tokenTypeRaw = getStringClaim(claims, "token_type", "USER");
        UnitMeshPrincipal.TokenType tokenType = "DELEGATED".equalsIgnoreCase(tokenTypeRaw)
                ? UnitMeshPrincipal.TokenType.DELEGATED
                : UnitMeshPrincipal.TokenType.USER;

        String username = getStringClaim(claims, "username", null);
        String email = getStringClaim(claims, "email", null);
        String status = getStringClaim(claims, "status", "ACTIVE");
        String clientId = getStringClaim(claims, "client_id", null);
        boolean emailVerified = getBooleanClaim(claims, "email_verified", true);
        Set<String> roles = getStringSetClaim(claims, "roles");
        Set<String> scopes = getStringSetClaim(claims, "scopes");
        if (scopes.isEmpty()) {
            String scopeStr = getStringClaim(claims, "scope", null);
            if (scopeStr != null && !scopeStr.isBlank()) {
                scopes = new LinkedHashSet<>(Arrays.asList(scopeStr.trim().split("\\s+")));
            }
        }

        return new UnitMeshPrincipal(
                tokenType,
                sub,
                username,
                email,
                null,
                null,
                null,
                clientId,
                roles,
                scopes,
                emailVerified,
                status
        );
    }

    private UnitMeshPrincipal toPlatformPrincipal(JWTClaimsSet claims) {
        String projectId = getStringClaim(claims, "project_id", claims.getSubject());
        if (projectId == null || projectId.isBlank()) {
            throw new UnitMeshException(ErrorCode.UNAUTHENTICATED, "Missing project_id claim");
        }
        String ownerUserId = getStringClaim(claims, "owner_user_id", null);
        String keyPrefix = getStringClaim(claims, "key_prefix", null);
        Set<String> scopes = getStringSetClaim(claims, "scopes");

        return new UnitMeshPrincipal(
                UnitMeshPrincipal.TokenType.PROJECT,
                null,
                null,
                null,
                projectId,
                ownerUserId,
                keyPrefix,
                null,
                Set.of(),
                scopes,
                true,
                "ACTIVE"
        );
    }

    private String getStringClaim(JWTClaimsSet claims, String name, String defaultValue) {
        Object val = claims.getClaim(name);
        return val != null ? val.toString() : defaultValue;
    }

    private boolean getBooleanClaim(JWTClaimsSet claims, String name, boolean defaultValue) {
        Object val = claims.getClaim(name);
        if (val instanceof Boolean b) {
            return b;
        }
        if (val != null) {
            return Boolean.parseBoolean(val.toString());
        }
        return defaultValue;
    }

    private Set<String> getStringSetClaim(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        if (val instanceof Collection<?> col) {
            Set<String> set = new LinkedHashSet<>();
            for (Object item : col) {
                if (item != null) {
                    set.add(item.toString());
                }
            }
            return set;
        }
        if (val instanceof String s && !s.isBlank()) {
            return new LinkedHashSet<>(Arrays.asList(s.trim().split("[\\s,]+")));
        }
        return Set.of();
    }

    private record CachedJwkSet(JWKSet jwkSet, Instant fetchedAt) {
        boolean isExpired(long ttlSeconds) {
            return fetchedAt.plusSeconds(ttlSeconds).isBefore(Instant.now());
        }
    }
}
