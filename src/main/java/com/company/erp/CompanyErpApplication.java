package com.company.erp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.modulith.Modulithic;

@Modulithic(systemName = "Company ERP Pro", sharedModules = "shared")
@SpringBootApplication
@ConfigurationPropertiesScan
public class CompanyErpApplication {

    public static void main(String[] args) {
        SpringApplication.run(CompanyErpApplication.class, args);
    }
}
