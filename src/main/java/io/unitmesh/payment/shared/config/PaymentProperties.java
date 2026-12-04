package io.unitmesh.payment.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "unitmesh")
public class PaymentProperties {

    private Jwt jwt = new Jwt();
    private Internal internal = new Internal();
    private Bootstrap bootstrap = new Bootstrap();
    private Burn burn = new Burn();
    private Outbox outbox = new Outbox();
    private RateLimit rateLimit = new RateLimit();
    private Cors cors = new Cors();

    public Jwt getJwt() { return jwt; }
    public void setJwt(Jwt jwt) { this.jwt = jwt; }
    public Internal getInternal() { return internal; }
    public void setInternal(Internal internal) { this.internal = internal; }
    public Bootstrap getBootstrap() { return bootstrap; }
    public void setBootstrap(Bootstrap bootstrap) { this.bootstrap = bootstrap; }
    public Burn getBurn() { return burn; }
    public void setBurn(Burn burn) { this.burn = burn; }
    public Outbox getOutbox() { return outbox; }
    public void setOutbox(Outbox outbox) { this.outbox = outbox; }
    public RateLimit getRateLimit() { return rateLimit; }
    public void setRateLimit(RateLimit rateLimit) { this.rateLimit = rateLimit; }
    public Cors getCors() { return cors; }
    public void setCors(Cors cors) { this.cors = cors; }

    public static class Jwt {
        private String identityIssuer = "http://unitmesh-identity-service:8081";
        private String identityJwksUrl = "http://unitmesh-identity-service:8081/.well-known/jwks.json";
        private String platformIssuer = "http://unitmesh-platform-service:8083";
        private String platformJwksUrl = "http://unitmesh-platform-service:8083/.well-known/jwks.json";
        private long jwksCacheTtlSeconds = 300;

        public String getIdentityIssuer() { return identityIssuer; }
        public void setIdentityIssuer(String identityIssuer) { this.identityIssuer = identityIssuer; }
        public String getIdentityJwksUrl() { return identityJwksUrl; }
        public void setIdentityJwksUrl(String identityJwksUrl) { this.identityJwksUrl = identityJwksUrl; }
        public String getPlatformIssuer() { return platformIssuer; }
        public void setPlatformIssuer(String platformIssuer) { this.platformIssuer = platformIssuer; }
        public String getPlatformJwksUrl() { return platformJwksUrl; }
        public void setPlatformJwksUrl(String platformJwksUrl) { this.platformJwksUrl = platformJwksUrl; }
        public long getJwksCacheTtlSeconds() { return jwksCacheTtlSeconds; }
        public void setJwksCacheTtlSeconds(long jwksCacheTtlSeconds) { this.jwksCacheTtlSeconds = jwksCacheTtlSeconds; }
    }

    public static class Internal {
        private String serviceToken = "unitmesh-dev-internal-token";
        private String identityUrl = "http://unitmesh-identity-service:8081";
        private String platformUrl = "http://unitmesh-platform-service:8083";

        public String getServiceToken() { return serviceToken; }
        public void setServiceToken(String serviceToken) { this.serviceToken = serviceToken; }
        public String getIdentityUrl() { return identityUrl; }
        public void setIdentityUrl(String identityUrl) { this.identityUrl = identityUrl; }
        public String getPlatformUrl() { return platformUrl; }
        public void setPlatformUrl(String platformUrl) { this.platformUrl = platformUrl; }
    }

    public static class Bootstrap {
        private String baseCurrencyCode = "HTS";
        private String baseCurrencyName = "UnitMesh HTS";
        private String baseCurrencySymbol = "HTS";
        private int baseCurrencyDecimals = 2;

        public String getBaseCurrencyCode() { return baseCurrencyCode; }
        public void setBaseCurrencyCode(String baseCurrencyCode) { this.baseCurrencyCode = baseCurrencyCode; }
        public String getBaseCurrencyName() { return baseCurrencyName; }
        public void setBaseCurrencyName(String baseCurrencyName) { this.baseCurrencyName = baseCurrencyName; }
        public String getBaseCurrencySymbol() { return baseCurrencySymbol; }
        public void setBaseCurrencySymbol(String baseCurrencySymbol) { this.baseCurrencySymbol = baseCurrencySymbol; }
        public int getBaseCurrencyDecimals() { return baseCurrencyDecimals; }
        public void setBaseCurrencyDecimals(int baseCurrencyDecimals) { this.baseCurrencyDecimals = baseCurrencyDecimals; }
    }

    public static class Burn {
        private boolean systemCurrencyEnabled = true;

        public boolean isSystemCurrencyEnabled() { return systemCurrencyEnabled; }
        public void setSystemCurrencyEnabled(boolean systemCurrencyEnabled) { this.systemCurrencyEnabled = systemCurrencyEnabled; }
    }

    public static class Outbox {
        private boolean enabled = true;
        private long pollIntervalMs = 5000;
        private int batchSize = 50;
        private int maxAttempts = 10;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getPollIntervalMs() { return pollIntervalMs; }
        public void setPollIntervalMs(long pollIntervalMs) { this.pollIntervalMs = pollIntervalMs; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int moneyRequestsPerMinute = 120;
        private int generalRequestsPerMinute = 600;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getMoneyRequestsPerMinute() { return moneyRequestsPerMinute; }
        public void setMoneyRequestsPerMinute(int moneyRequestsPerMinute) { this.moneyRequestsPerMinute = moneyRequestsPerMinute; }
        public int getGeneralRequestsPerMinute() { return generalRequestsPerMinute; }
        public void setGeneralRequestsPerMinute(int generalRequestsPerMinute) { this.generalRequestsPerMinute = generalRequestsPerMinute; }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:3000", "http://localhost:8080"));

        public List<String> getAllowedOrigins() { return allowedOrigins; }
        public void setAllowedOrigins(List<String> allowedOrigins) { this.allowedOrigins = allowedOrigins; }
    }
}
