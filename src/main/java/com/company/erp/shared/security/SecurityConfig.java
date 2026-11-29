package com.company.erp.shared.security;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.company.erp.shared.config.ErpProperties;

/**
 * Security architecture: stateful server-side sessions stored in Redis (Spring Session), identified by
 * an HttpOnly, SameSite=Lax cookie. CSRF protection uses the double-submit cookie pattern
 * ({@code XSRF-TOKEN} cookie + {@code X-XSRF-TOKEN} header). No tokens are ever exposed to JavaScript
 * beyond the CSRF token. Authorization of business actions is enforced in application services via
 * {@link AccessControl}; this chain only enforces authentication.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String[] PUBLIC_AUTH_ENDPOINTS = {
            "/api/v1/auth/login", "/api/v1/auth/mfa/verify", "/api/v1/auth/csrf", "/api/v1/auth/session"
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ErpProperties properties) throws Exception {
        boolean apiDocsPublic = properties.security() != null && properties.security().apiDocsPublic();
        http
                // Shopify webhooks authenticate with an HMAC over the raw body instead of session + CSRF token
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers("/api/v1/shopify/webhooks"))
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(f -> f.changeSessionId()))
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository()))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"))
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/**").permitAll(); // only served on the internal management port
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/mfa/verify").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf", "/api/v1/auth/session").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/shopify/webhooks").permitAll();
                    // the callback itself requires the signed-in user that started the flow (checked against the OAuth state)
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/shopify/oauth/callback").permitAll();
                    if (apiDocsPublic) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.requestMatchers("/api/**").authenticated();
                    auth.requestMatchers("/error").permitAll();
                    auth.anyRequest().denyAll();
                })
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> writeProblem(res, HttpStatus.UNAUTHORIZED,
                                "UNAUTHENTICATED", "Authentication required"))
                        .accessDeniedHandler((req, res, ex) -> writeProblem(res, HttpStatus.FORBIDDEN,
                                "CSRF_OR_ACCESS_DENIED", "Access denied")));
        return http.build();
    }

    private static void writeProblem(jakarta.servlet.http.HttpServletResponse res, HttpStatus status, String code,
            String detail) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.getWriter().write("{\"status\":" + status.value() + ",\"title\":\"" + status.getReasonPhrase()
                + "\",\"code\":\"" + code + "\",\"detail\":\"" + detail + "\"}");
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(ErpProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = properties.cors() == null ? List.of() : properties.cors().allowedOrigins();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "X-Company-Id", "Accept-Language"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
