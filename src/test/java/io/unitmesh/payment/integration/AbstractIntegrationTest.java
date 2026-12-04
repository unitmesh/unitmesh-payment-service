package io.unitmesh.payment.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.unitmesh.payment.ledger.LedgerEntryRepository;
import io.unitmesh.payment.ledger.PostingPreCommitHook;
import io.unitmesh.payment.security.DualIssuerJwtValidator;
import io.unitmesh.payment.shared.config.PaymentProperties;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final MySQLContainer<?> MYSQL;
    protected static final RSAKey IDENTITY_KEY;
    protected static final RSAKey PLATFORM_KEY;

    static {
        MYSQL = new MySQLContainer<>("mysql:8.0")
                .withDatabaseName("unitmesh_payment")
                .withUsername("unitmesh")
                .withPassword("unitmesh")
                .withCommand("--default-time-zone=+00:00");
        MYSQL.start();

        try {
            IDENTITY_KEY = new RSAKeyGenerator(2048).keyID("identity-test-key-1").generate();
            PLATFORM_KEY = new RSAKeyGenerator(2048).keyID("platform-test-key-1").generate();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate test RSA keys", ex);
        }
    }

    @DynamicPropertySource
    static void registerDatasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl() + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectionTimeZone=UTC");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected DualIssuerJwtValidator jwtValidator;

    @Autowired
    protected PaymentProperties properties;

    @Autowired
    protected LedgerEntryRepository ledgerEntryRepository;

    @MockitoSpyBean
    protected PostingPreCommitHook preCommitHook;

    @BeforeEach
    void registerTestJwks() {
        reset(preCommitHook);
        jwtValidator.registerStaticJwkSet(properties.getJwt().getIdentityIssuer(), new JWKSet(IDENTITY_KEY.toPublicJWK()));
        jwtValidator.registerStaticJwkSet(properties.getJwt().getPlatformIssuer(), new JWKSet(PLATFORM_KEY.toPublicJWK()));
    }

    protected String signUserJwt(String userId, String username, List<String> roles, boolean emailVerified, String status) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(properties.getJwt().getIdentityIssuer())
                    .subject(userId)
                    .claim("username", username)
                    .claim("email", username + "@unitmesh.test")
                    .claim("email_verified", emailVerified)
                    .claim("status", status)
                    .claim("roles", roles)
                    .claim("token_type", "USER")
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(Instant.now()))
                    .expirationTime(Date.from(Instant.now().plusSeconds(900)))
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(IDENTITY_KEY.getKeyID()).build(),
                    claims
            );
            jwt.sign(new RSASSASigner(IDENTITY_KEY));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected String signDelegatedJwt(String userId, String username, String clientId, List<String> scopes) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(properties.getJwt().getIdentityIssuer())
                    .subject(userId)
                    .claim("username", username)
                    .claim("email_verified", true)
                    .claim("status", "ACTIVE")
                    .claim("roles", List.of("USER"))
                    .claim("token_type", "DELEGATED")
                    .claim("client_id", clientId)
                    .claim("scopes", scopes)
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(Instant.now()))
                    .expirationTime(Date.from(Instant.now().plusSeconds(900)))
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(IDENTITY_KEY.getKeyID()).build(),
                    claims
            );
            jwt.sign(new RSASSASigner(IDENTITY_KEY));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected String signProjectJwt(String projectId, String ownerUserId, List<String> scopes) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(properties.getJwt().getPlatformIssuer())
                    .subject(projectId)
                    .claim("project_id", projectId)
                    .claim("owner_user_id", ownerUserId)
                    .claim("key_prefix", "um_live_test")
                    .claim("scopes", scopes)
                    .claim("token_type", "PROJECT")
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(Instant.now()))
                    .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(PLATFORM_KEY.getKeyID()).build(),
                    claims
            );
            jwt.sign(new RSASSASigner(PLATFORM_KEY));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected void assertEntireLedgerBalanced() {
        assertThat(ledgerEntryRepository.findUnbalancedTransactions())
                .as("Every posted transaction must satisfy SUM(DEBIT) == SUM(CREDIT) per currency")
                .isEmpty();
    }
}
