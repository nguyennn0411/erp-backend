package com.company.erp.shared.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Typed application configuration. Secrets (encryption key, bootstrap password) must be provided
 * through environment variables, never committed.
 */
@ConfigurationProperties("erp")
public record ErpProperties(
        Security security,
        Cors cors,
        Bootstrap bootstrap,
        RateLimit rateLimit,
        Company company) {

    public record Security(
            /** Base64 encoded 256-bit key used for AES-GCM encryption of secrets at rest. */
            String encryptionKey,
            @DefaultValue("Company ERP Pro") String mfaIssuer,
            @DefaultValue("5") int maxFailedLogins,
            @DefaultValue("15") int lockoutMinutes,
            @DefaultValue("false") boolean apiDocsPublic) {
    }

    public record Cors(@DefaultValue("http://localhost:3000") List<String> allowedOrigins) {
    }

    public record Bootstrap(String adminEmail, String adminPassword, @DefaultValue("System Administrator") String adminName) {
    }

    public record RateLimit(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("30") int loginPerIpPerWindow,
            @DefaultValue("10") int loginPerAccountPerWindow,
            @DefaultValue("15") int loginWindowMinutes,
            @DefaultValue("600") int apiPerMinute) {
    }

    public record Company(@DefaultValue("false") boolean selfServiceCreation) {
    }
}
