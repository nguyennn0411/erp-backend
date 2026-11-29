package com.company.erp.modules.identity.application;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.CurrentUser;

/**
 * Blocks every API except authentication and own-account endpoints while the user must change an
 * initial / reset password. Enforced server side, not just by the UI.
 */
@Configuration
class PasswordChangeRequiredInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**")
                .excludePathPatterns("/api/v1/auth/**", "/api/v1/account", "/api/v1/account/password")
                .order(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        CurrentUser.find().filter(u -> u.mustChangePassword()).ifPresent(u -> {
            throw new ErpException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "You must change your password first");
        });
        return true;
    }
}
