package com.company.erp.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI erpOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Company ERP Pro API").version("v1")
                        .description("Session cookie authentication (ERP_SESSION) with CSRF double-submit "
                                + "(X-XSRF-TOKEN header). Company scoped endpoints require the X-Company-Id header."))
                .components(new Components()
                        .addSecuritySchemes("session", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE).name("ERP_SESSION"))
                        .addParameters("companyHeader", new HeaderParameter().name("X-Company-Id")
                                .description("Active company id").required(false)))
                .addSecurityItem(new SecurityRequirement().addList("session"));
    }
}
