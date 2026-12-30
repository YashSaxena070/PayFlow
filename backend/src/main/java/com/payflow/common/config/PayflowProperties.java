package com.payflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Typed view of every {@code payflow.*} setting. See application.yml for defaults and the
 * environment variables that drive them.
 */
@ConfigurationProperties(prefix = "payflow")
public class PayflowProperties {

    private String environment = "sandbox";
    private String publicApiUrl = "http://localhost:8080";
    private String checkoutUrl = "http://localhost:5173";
    private final Security security = new Security();
    private final RateLimit rateLimit = new RateLimit();
    private final Bootstrap bootstrap = new Bootstrap();
    private final Checkout checkout = new Checkout();
    private final Routing routing = new Routing();
    private final Gateway gateway = new Gateway();
    private final Jobs jobs = new Jobs();
    private final Outbox outbox = new Outbox();
    private final Kafka kafka = new Kafka();
    private final Webhooks webhooks = new Webhooks();
    private final Reconciliation reconciliation = new Reconciliation();
    private final Connectors connectors = new Connectors();
    private final Providers providers = new Providers();

    public boolean isProduction() {
        return "production".equalsIgnoreCase(environment) || "live".equalsIgnoreCase(environment);
    }

    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getPublicApiUrl() { return stripTrailingSlash(publicApiUrl); }
    public void setPublicApiUrl(String publicApiUrl) { this.publicApiUrl = publicApiUrl; }
    public String getCheckoutUrl() { return stripTrailingSlash(checkoutUrl); }
    public void setCheckoutUrl(String checkoutUrl) { this.checkoutUrl = checkoutUrl; }
    public Security getSecurity() { return security; }
    public RateLimit getRateLimit() { return rateLimit; }
    public Bootstrap getBootstrap() { return bootstrap; }
    public Checkout getCheckout() { return checkout; }
    public Routing getRouting() { return routing; }
    public Gateway getGateway() { return gateway; }
    public Jobs getJobs() { return jobs; }
    public Outbox getOutbox() { return outbox; }
    public Kafka getKafka() { return kafka; }
    public Webhooks getWebhooks() { return webhooks; }
    public Reconciliation getReconciliation() { return reconciliation; }
    public Connectors getConnectors() { return connectors; }
    public Providers getProviders() { return providers; }

    static String stripTrailingSlash(String value) {
        if (value == null) return null;
        String v = value.strip();
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }

    public static class Security {
        private final Jwt jwt = new Jwt();
        private String encryptionKey = "";
        private boolean allowEphemeralSecrets = false;
        private int bcryptStrength = 12;
        private String corsAllowedOrigins = "";
        private boolean signupEnabled = true;
        private String metricsToken = "";
        /** Header a trusted edge proxy sets to the real client IP (True-Client-IP behind Cloudflare/Render). */
        private String clientIpHeader = "";
        private final Login login = new Login();

        public Jwt getJwt() { return jwt; }
        public String getEncryptionKey() { return encryptionKey; }
        public void setEncryptionKey(String encryptionKey) { this.encryptionKey = encryptionKey; }
        public boolean isAllowEphemeralSecrets() { return allowEphemeralSecrets; }
        public void setAllowEphemeralSecrets(boolean allowEphemeralSecrets) { this.allowEphemeralSecrets = allowEphemeralSecrets; }
        public int getBcryptStrength() { return bcryptStrength; }
        public void setBcryptStrength(int bcryptStrength) { this.bcryptStrength = bcryptStrength; }
        public String getCorsAllowedOrigins() { return corsAllowedOrigins; }
        public void setCorsAllowedOrigins(String corsAllowedOrigins) { this.corsAllowedOrigins = corsAllowedOrigins; }
        public List<String> corsOriginList() {
            if (corsAllowedOrigins == null || corsAllowedOrigins.isBlank()) return List.of();
            return Arrays.stream(corsAllowedOrigins.split(",")).map(String::strip).map(PayflowProperties::stripTrailingSlash)
                    .filter(s -> !s.isEmpty()).toList();
        }
        public boolean isSignupEnabled() { return signupEnabled; }
        public void setSignupEnabled(boolean signupEnabled) { this.signupEnabled = signupEnabled; }
        public String getMetricsToken() { return metricsToken; }
        public String getClientIpHeader() { return clientIpHeader; }
        public void setClientIpHeader(String clientIpHeader) { this.clientIpHeader = clientIpHeader; }
        public void setMetricsToken(String metricsToken) { this.metricsToken = metricsToken; }
        public Login getLogin() { return login; }
    }

    public static class Jwt {
        private String secret = "";
        private Duration ttl = Duration.ofHours(8);
        private String issuer = "fluxpay";

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public Duration getTtl() { return ttl; }
        public void setTtl(Duration ttl) { this.ttl = ttl; }
        public String getIssuer() { return issuer; }
        public void setIssuer(String issuer) { this.issuer = issuer; }
    }

    public static class Login {
        private int maxFailures = 5;
        private Duration lockout = Duration.ofMinutes(15);

        public int getMaxFailures() { return maxFailures; }
        public void setMaxFailures(int maxFailures) { this.maxFailures = maxFailures; }
        public Duration getLockout() { return lockout; }
        public void setLockout(Duration lockout) { this.lockout = lockout; }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int apiRequestsPerMinute = 600;
        private int authRequestsPerMinute = 20;
        private int publicRequestsPerMinute = 120;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getApiRequestsPerMinute() { return apiRequestsPerMinute; }
        public void setApiRequestsPerMinute(int apiRequestsPerMinute) { this.apiRequestsPerMinute = apiRequestsPerMinute; }
        public int getAuthRequestsPerMinute() { return authRequestsPerMinute; }
        public void setAuthRequestsPerMinute(int authRequestsPerMinute) { this.authRequestsPerMinute = authRequestsPerMinute; }
        public int getPublicRequestsPerMinute() { return publicRequestsPerMinute; }
        public void setPublicRequestsPerMinute(int publicRequestsPerMinute) { this.publicRequestsPerMinute = publicRequestsPerMinute; }
    }

    public static class Bootstrap {
        private String adminEmail = "";
        private String adminPassword = "";
        private String adminName = "Administrator";
        private String merchantName = "";
        private boolean resetPassword = false;

        public boolean isResetPassword() { return resetPassword; }
        public void setResetPassword(boolean resetPassword) { this.resetPassword = resetPassword; }
        public String getAdminEmail() { return adminEmail; }
        public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }
        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
        public String getAdminName() { return adminName; }
        public void setAdminName(String adminName) { this.adminName = adminName; }
        public String getMerchantName() { return merchantName; }
        public void setMerchantName(String merchantName) { this.merchantName = merchantName; }
    }

    public static class Checkout {
        private Duration sessionTtl = Duration.ofMinutes(30);
        private Duration returnTokenTtl = Duration.ofHours(2);

        public Duration getSessionTtl() { return sessionTtl; }
        public void setSessionTtl(Duration sessionTtl) { this.sessionTtl = sessionTtl; }
        public Duration getReturnTokenTtl() { return returnTokenTtl; }
        public void setReturnTokenTtl(Duration returnTokenTtl) { this.returnTokenTtl = returnTokenTtl; }
    }

    public static class Routing {
        private int maxAttemptsPerPayment = 3;
        private Duration successRateWindow = Duration.ofHours(24);
        private int successRateMinSamples = 20;
        private int successRateExplorationPercent = 5;

        public int getMaxAttemptsPerPayment() { return maxAttemptsPerPayment; }
        public void setMaxAttemptsPerPayment(int maxAttemptsPerPayment) { this.maxAttemptsPerPayment = maxAttemptsPerPayment; }
        public Duration getSuccessRateWindow() { return successRateWindow; }
        public void setSuccessRateWindow(Duration successRateWindow) { this.successRateWindow = successRateWindow; }
        public int getSuccessRateMinSamples() { return successRateMinSamples; }
        public void setSuccessRateMinSamples(int successRateMinSamples) { this.successRateMinSamples = successRateMinSamples; }
        public int getSuccessRateExplorationPercent() { return successRateExplorationPercent; }
        public void setSuccessRateExplorationPercent(int successRateExplorationPercent) { this.successRateExplorationPercent = successRateExplorationPercent; }
    }

    public static class Gateway {
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration readTimeout = Duration.ofSeconds(20);
        private final CircuitBreaker circuitBreaker = new CircuitBreaker();

        public Duration getConnectTimeout() { return connectTimeout; }
        public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
        public Duration getReadTimeout() { return readTimeout; }
        public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }
        public CircuitBreaker getCircuitBreaker() { return circuitBreaker; }
    }

    public static class CircuitBreaker {
        private float failureRateThreshold = 50;
        private int slidingWindowSize = 20;
        private int minimumNumberOfCalls = 8;
        private Duration waitDurationInOpenState = Duration.ofSeconds(30);
        private int permittedCallsInHalfOpenState = 3;

        public float getFailureRateThreshold() { return failureRateThreshold; }
        public void setFailureRateThreshold(float failureRateThreshold) { this.failureRateThreshold = failureRateThreshold; }
        public int getSlidingWindowSize() { return slidingWindowSize; }
        public void setSlidingWindowSize(int slidingWindowSize) { this.slidingWindowSize = slidingWindowSize; }
        public int getMinimumNumberOfCalls() { return minimumNumberOfCalls; }
        public void setMinimumNumberOfCalls(int minimumNumberOfCalls) { this.minimumNumberOfCalls = minimumNumberOfCalls; }
        public Duration getWaitDurationInOpenState() { return waitDurationInOpenState; }
        public void setWaitDurationInOpenState(Duration waitDurationInOpenState) { this.waitDurationInOpenState = waitDurationInOpenState; }
        public int getPermittedCallsInHalfOpenState() { return permittedCallsInHalfOpenState; }
        public void setPermittedCallsInHalfOpenState(int permittedCallsInHalfOpenState) { this.permittedCallsInHalfOpenState = permittedCallsInHalfOpenState; }
    }

    public static class Jobs {
        private boolean enabled = true;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class Outbox {
        private Duration relayInterval = Duration.ofSeconds(1);
        private int batchSize = 100;
        private Duration retention = Duration.ofDays(90);

        public Duration getRetention() { return retention; }
        public void setRetention(Duration retention) { this.retention = retention; }
        public Duration getRelayInterval() { return relayInterval; }
        public void setRelayInterval(Duration relayInterval) { this.relayInterval = relayInterval; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    }

    public static class Kafka {
        private boolean enabled = false;
        private String topic = "fluxpay.events";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }
    }

    public static class Webhooks {
        private Duration deliveryInterval = Duration.ofSeconds(2);
        private int batchSize = 50;
        private int maxAttempts = 12;
        private Duration timeout = Duration.ofSeconds(10);
        private boolean allowPrivateTargets = false;

        public Duration getDeliveryInterval() { return deliveryInterval; }
        public void setDeliveryInterval(Duration deliveryInterval) { this.deliveryInterval = deliveryInterval; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
        public Duration getTimeout() { return timeout; }
        public void setTimeout(Duration timeout) { this.timeout = timeout; }
        public boolean isAllowPrivateTargets() { return allowPrivateTargets; }
        public void setAllowPrivateTargets(boolean allowPrivateTargets) { this.allowPrivateTargets = allowPrivateTargets; }
    }

    public static class Reconciliation {
        private boolean enabled = true;
        private Duration interval = Duration.ofMinutes(2);
        private Duration staleAfter = Duration.ofMinutes(10);
        private Duration pollAfter = Duration.ofMinutes(2);
        private Duration refundStuckAfter = Duration.ofHours(48);
        private int batchSize = 100;

        public Duration getPollAfter() { return pollAfter; }
        public void setPollAfter(Duration pollAfter) { this.pollAfter = pollAfter; }
        public Duration getRefundStuckAfter() { return refundStuckAfter; }
        public void setRefundStuckAfter(Duration refundStuckAfter) { this.refundStuckAfter = refundStuckAfter; }

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public Duration getInterval() { return interval; }
        public void setInterval(Duration interval) { this.interval = interval; }
        public Duration getStaleAfter() { return staleAfter; }
        public void setStaleAfter(Duration staleAfter) { this.staleAfter = staleAfter; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    }

    public static class Connectors {
        // Off by default: every merchant connects its own gateway accounts. Platform keys would let anyone who
        // signs up take payments into the operator's gateway accounts.
        private boolean platformCredentialsEnabled = false;
        private boolean autoEnablePlatformConnectors = false;

        public boolean isPlatformCredentialsEnabled() { return platformCredentialsEnabled; }
        public void setPlatformCredentialsEnabled(boolean platformCredentialsEnabled) { this.platformCredentialsEnabled = platformCredentialsEnabled; }
        public boolean isAutoEnablePlatformConnectors() { return autoEnablePlatformConnectors; }
        public void setAutoEnablePlatformConnectors(boolean autoEnablePlatformConnectors) { this.autoEnablePlatformConnectors = autoEnablePlatformConnectors; }
    }

    public static class Providers {
        private final Stripe stripe = new Stripe();
        private final Razorpay razorpay = new Razorpay();
        private final Cashfree cashfree = new Cashfree();
        private final PayU payu = new PayU();
        private final Adyen adyen = new Adyen();

        public Stripe getStripe() { return stripe; }
        public Razorpay getRazorpay() { return razorpay; }
        public Cashfree getCashfree() { return cashfree; }
        public PayU getPayu() { return payu; }
        public Adyen getAdyen() { return adyen; }
    }

    public static class Stripe {
        private String secretKey = "";
        private String webhookSecret = "";
        private String baseUrl = "https://api.stripe.com";

        public String getSecretKey() { return secretKey; }
        public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
        public String getWebhookSecret() { return webhookSecret; }
        public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
        public String getBaseUrl() { return stripTrailingSlash(baseUrl); }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    }

    public static class Razorpay {
        private String keyId = "";
        private String keySecret = "";
        private String webhookSecret = "";
        private String baseUrl = "https://api.razorpay.com";

        public String getKeyId() { return keyId; }
        public void setKeyId(String keyId) { this.keyId = keyId; }
        public String getKeySecret() { return keySecret; }
        public void setKeySecret(String keySecret) { this.keySecret = keySecret; }
        public String getWebhookSecret() { return webhookSecret; }
        public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
        /** Base URL without a version segment; the adapter appends /v1. */
        public String getBaseUrl() {
            String url = stripTrailingSlash(baseUrl);
            return url != null && url.endsWith("/v1") ? url.substring(0, url.length() - 3) : url;
        }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    }

    public static class Cashfree {
        private String appId = "";
        private String secretKey = "";
        private String mode = "TEST";
        private String apiVersion = "2023-08-01";
        private String testBaseUrl = "https://sandbox.cashfree.com/pg";
        private String liveBaseUrl = "https://api.cashfree.com/pg";

        public String getAppId() { return appId; }
        public void setAppId(String appId) { this.appId = appId; }
        public String getSecretKey() { return secretKey; }
        public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public String getApiVersion() { return apiVersion; }
        public void setApiVersion(String apiVersion) { this.apiVersion = apiVersion; }
        public String getTestBaseUrl() { return stripTrailingSlash(testBaseUrl); }
        public void setTestBaseUrl(String testBaseUrl) { this.testBaseUrl = testBaseUrl; }
        public String getLiveBaseUrl() { return stripTrailingSlash(liveBaseUrl); }
        public void setLiveBaseUrl(String liveBaseUrl) { this.liveBaseUrl = liveBaseUrl; }
    }

    public static class PayU {
        private String merchantKey = "";
        private String salt = "";
        private String mode = "TEST";
        private String testBaseUrl = "https://test.payu.in";
        private String liveBaseUrl = "https://secure.payu.in";
        private String testInfoUrl = "https://test.payu.in/merchant/postservice.php?form=2";
        private String liveInfoUrl = "https://info.payu.in/merchant/postservice.php?form=2";

        public String getMerchantKey() { return merchantKey; }
        public void setMerchantKey(String merchantKey) { this.merchantKey = merchantKey; }
        public String getSalt() { return salt; }
        public void setSalt(String salt) { this.salt = salt; }
        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public String getTestBaseUrl() { return stripTrailingSlash(testBaseUrl); }
        public void setTestBaseUrl(String testBaseUrl) { this.testBaseUrl = testBaseUrl; }
        public String getLiveBaseUrl() { return stripTrailingSlash(liveBaseUrl); }
        public void setLiveBaseUrl(String liveBaseUrl) { this.liveBaseUrl = liveBaseUrl; }
        public String getTestInfoUrl() { return testInfoUrl; }
        public void setTestInfoUrl(String testInfoUrl) { this.testInfoUrl = testInfoUrl; }
        public String getLiveInfoUrl() { return liveInfoUrl; }
        public void setLiveInfoUrl(String liveInfoUrl) { this.liveInfoUrl = liveInfoUrl; }
    }

    public static class Adyen {
        private String apiKey = "";
        private String merchantAccount = "";
        private String hmacKey = "";
        private String mode = "TEST";
        private String testBaseUrl = "https://checkout-test.adyen.com";
        private String liveUrlPrefix = "";

        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getMerchantAccount() { return merchantAccount; }
        public void setMerchantAccount(String merchantAccount) { this.merchantAccount = merchantAccount; }
        public String getHmacKey() { return hmacKey; }
        public void setHmacKey(String hmacKey) { this.hmacKey = hmacKey; }
        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        /** Base URL without a version segment; the adapter appends /v71. */
        public String getTestBaseUrl() {
            String url = stripTrailingSlash(testBaseUrl);
            return url != null ? url.replaceAll("/v\\d+$", "") : null;
        }
        public void setTestBaseUrl(String testBaseUrl) { this.testBaseUrl = testBaseUrl; }
        public String getLiveUrlPrefix() { return liveUrlPrefix; }
        public void setLiveUrlPrefix(String liveUrlPrefix) { this.liveUrlPrefix = liveUrlPrefix; }
    }
}
