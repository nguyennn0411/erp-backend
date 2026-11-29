package com.company.erp.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * Explicit session cookie hardening (independent of the servlet container):
 * {@code ERP_SESSION; HttpOnly; SameSite=Lax; Secure (production)}.
 */
@Configuration
public class SessionCookieConfig {

    public static final String COOKIE_NAME = "ERP_SESSION";

    @Bean
    CookieSerializer cookieSerializer(@Value("${erp.security.secure-cookies:false}") boolean secure) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName(COOKIE_NAME);
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Lax");
        serializer.setUseSecureCookie(secure);
        serializer.setCookiePath("/");
        return serializer;
    }
}
