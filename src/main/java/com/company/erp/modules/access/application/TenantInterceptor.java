package com.company.erp.modules.access.application;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.company.erp.modules.access.domain.Membership;
import com.company.erp.modules.access.repository.MembershipRepository;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.company.CompanyDirectory.CompanySummary;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AuthenticatedUser;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.tenant.TenantContext;

/**
 * Resolves the active company from {@code X-Company-Id} and verifies on every request that the user
 * has an ACTIVE membership in an ACTIVE company (super admins excepted). Loads the user's grants for
 * that company only, so data and permissions of other companies can never leak into the request.
 */
@Configuration
class TenantInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final MembershipRepository memberships;
    private final CompanyDirectory companies;

    TenantInterceptor(MembershipRepository memberships, CompanyDirectory companies) {
        this.memberships = memberships;
        this.companies = companies;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**").excludePathPatterns("/api/v1/auth/**").order(10);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        TenantContext.clear();
        String header = request.getHeader(TenantContext.HEADER);
        AuthenticatedUser user = CurrentUser.find().orElse(null);
        if (header == null || header.isBlank() || user == null) {
            return true;
        }
        UUID companyId;
        try {
            companyId = UUID.fromString(header.trim());
        } catch (IllegalArgumentException e) {
            throw ErpException.badRequest("INVALID_COMPANY_HEADER", "X-Company-Id must be a UUID");
        }
        CompanySummary company = companies.findById(companyId).filter(CompanySummary::active)
                .orElseThrow(() -> ErpException.forbidden("COMPANY_ACCESS_DENIED", "No access to this company"));
        Membership membership = memberships.findByCompanyIdAndUserId(companyId, user.id())
                .filter(m -> m.getStatus() == Membership.Status.ACTIVE).orElse(null);
        if (membership == null && !user.superAdmin()) {
            throw ErpException.forbidden("COMPANY_ACCESS_DENIED", "No access to this company");
        }
        if (company.requireMfa() && !user.mfaEnabled()) {
            throw new ErpException(HttpStatus.FORBIDDEN, "MFA_REQUIRED_BY_COMPANY",
                    "This company requires two-factor authentication. Enable MFA in your account settings.");
        }
        List<TenantContext.Grant> grants = membership == null ? List.of()
                : memberships.findGrants(membership.getId(), companyId).stream()
                        .map(r -> new TenantContext.Grant(r.getPermission(), ScopeType.valueOf(r.getScopeType()), r.getScopeId()))
                        .toList();
        TenantContext.set(new TenantContext.Tenant(companyId, membership == null ? null : membership.getId(),
                user.superAdmin(), grants));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        TenantContext.clear();
    }
}
