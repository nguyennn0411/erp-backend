package com.company.erp.modules.shopify.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.shopify.domain.ShopifyConnection;

public interface ShopifyConnectionRepository extends JpaRepository<ShopifyConnection, UUID> {

    Optional<ShopifyConnection> findByStoreId(UUID storeId);

    Optional<ShopifyConnection> findByCompanyIdAndStoreId(UUID companyId, UUID storeId);

    List<ShopifyConnection> findByShopDomain(String shopDomain);

    /** Row lock serialising token refresh per store (rotation must not run twice concurrently). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ShopifyConnection c where c.id = :id")
    Optional<ShopifyConnection> lockById(@Param("id") UUID id);
}
