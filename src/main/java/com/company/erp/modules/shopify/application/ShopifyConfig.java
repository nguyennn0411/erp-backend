package com.company.erp.modules.shopify.application;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables the job worker / incremental-sync scheduler (each run checks {@code erp.shopify.jobs-enabled}). */
@Configuration
@EnableScheduling

class ShopifyConfig {
}
