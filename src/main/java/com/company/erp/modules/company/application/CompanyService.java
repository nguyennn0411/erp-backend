package com.company.erp.modules.company.application;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.CompanyCreatedEvent;
import com.company.erp.modules.company.domain.Company;
import com.company.erp.modules.company.repository.CompanyRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.config.ErpProperties;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;

@Service
public class CompanyService {

    public record CompanyView(UUID id, String code, String name, String legalName, String taxCode, String email,
            String phone, String website, String address, String baseCurrency, String timezone, String defaultLocale,
            short fiscalYearStartMonth, boolean requireMfa, String status, long version, Instant createdAt,
            Instant updatedAt) {
        static CompanyView of(Company c) {
            return new CompanyView(c.getId(), c.getCode(), c.getName(), c.getLegalName(), c.getTaxCode(), c.getEmail(),
                    c.getPhone(), c.getWebsite(), c.getAddress(), c.getBaseCurrency(), c.getTimezone(), c.getDefaultLocale(),
                    c.getFiscalYearStartMonth(), c.isRequireMfa(), c.getStatus().name(), c.getVersion(), c.getCreatedAt(),
                    c.getUpdatedAt());
        }
    }

    public record CreateCompanyCommand(String code, String name, String legalName, String taxCode, String baseCurrency,
            String timezone, String defaultLocale) {
    }

    private final CompanyRepository companies;
    private final AccessControl access;
    private final ApplicationEventPublisher events;
    private final AuditPublisher audit;
    private final boolean selfService;

    public CompanyService(CompanyRepository companies, AccessControl access, ApplicationEventPublisher events,
            AuditPublisher audit, ErpProperties properties) {
        this.companies = companies;
        this.access = access;
        this.events = events;
        this.audit = audit;
        this.selfService = properties.company() != null && properties.company().selfServiceCreation();
    }

    /** Super admins (or any user when self-service creation is enabled) may create a company; creator becomes owner. */
    @Transactional
    public CompanyView create(CreateCompanyCommand cmd) {
        var user = CurrentUser.require();
        if (!user.superAdmin() && !selfService) {
            throw new PermissionDeniedException("platform:company:create");
        }
        if (companies.existsByCodeIgnoreCase(cmd.code().trim())) {
            throw ErpException.conflict("COMPANY_CODE_TAKEN", "Company code already in use");
        }
        Company c = new Company(cmd.code(), cmd.name(), user.id());
        c.updateProfile(new Company.Profile(cmd.name(), cmd.legalName(), cmd.taxCode(), null, null, null, null,
                validCurrency(cmd.baseCurrency()), validZone(cmd.timezone()), cmd.defaultLocale(), null, null));
        companies.save(c);
        events.publishEvent(new CompanyCreatedEvent(c.getId(), user.id()));
        audit.recordFor(c.getId(), "company.created", "company", c.getId(), "Created company " + c.getName(),
                Map.of("code", c.getCode()));
        return CompanyView.of(c);
    }

    @Transactional(readOnly = true)
    public CompanyView current() {
        access.require("company:read");
        return CompanyView.of(load(access.requireCompanyId()));
    }

    @Transactional
    public CompanyView updateCurrent(Company.Profile profile, long expectedVersion) {
        access.require("company:update");
        Company c = load(access.requireCompanyId());
        if (c.getVersion() != expectedVersion) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The company was modified by someone else. Reload and try again.");
        }
        if (profile.requireMfa() != null && profile.requireMfa() != c.isRequireMfa()) {
            access.require("company:manage");
        }
        Map<String, Object> before = snapshot(c);
        c.updateProfile(new Company.Profile(profile.name(), profile.legalName(), profile.taxCode(), profile.email(),
                profile.phone(), profile.website(), profile.address(), validCurrency(profile.baseCurrency()),
                validZone(profile.timezone()), profile.defaultLocale(), profile.fiscalYearStartMonth(), profile.requireMfa()));
        companies.saveAndFlush(c);
        audit.record("company.updated", "company", c.getId(), "Updated company profile",
                Map.of("before", before, "after", snapshot(c)));
        return CompanyView.of(c);
    }

    private Company load(UUID id) {
        return companies.findById(id).orElseThrow(() -> ErpException.notFound("company"));
    }

    private static Map<String, Object> snapshot(Company c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", c.getName());
        m.put("legalName", c.getLegalName());
        m.put("taxCode", c.getTaxCode());
        m.put("baseCurrency", c.getBaseCurrency());
        m.put("timezone", c.getTimezone());
        m.put("requireMfa", c.isRequireMfa());
        return m;
    }

    private static String validCurrency(String code) {
        if (code == null) return null;
        try {
            return Currency.getInstance(code.toUpperCase()).getCurrencyCode();
        } catch (IllegalArgumentException e) {
            throw ErpException.badRequest("INVALID_CURRENCY", "Unknown ISO 4217 currency code");
        }
    }

    private static String validZone(String zone) {
        if (zone == null) return null;
        try {
            return ZoneId.of(zone).getId();
        } catch (RuntimeException e) {
            throw ErpException.badRequest("INVALID_TIMEZONE", "Unknown timezone");
        }
    }
}
