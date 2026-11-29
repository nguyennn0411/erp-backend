package com.company.erp.modules.shopify.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.shopify.domain.WebhookEvent;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    Optional<WebhookEvent> findByWebhookId(String webhookId);

    boolean existsByWebhookId(String webhookId);

    Page<WebhookEvent> findByCompanyIdAndStoreIdOrderByReceivedAtDesc(UUID companyId, UUID storeId, Pageable pageable);
}
