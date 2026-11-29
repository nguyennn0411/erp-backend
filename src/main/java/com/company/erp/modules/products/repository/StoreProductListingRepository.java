package com.company.erp.modules.products.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.products.domain.StoreProductListing;

public interface StoreProductListingRepository extends JpaRepository<StoreProductListing, UUID> {

    Optional<StoreProductListing> findByStoreIdAndExternalId(UUID storeId, String externalId);

    List<StoreProductListing> findByCompanyIdAndProductIdIn(UUID companyId, Collection<UUID> productIds);

    long countByStoreIdAndDeletedAtIsNull(UUID storeId);
}
