package com.company.erp.modules.products.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.products.domain.StoreVariantListing;

public interface StoreVariantListingRepository extends JpaRepository<StoreVariantListing, UUID> {

    Optional<StoreVariantListing> findByStoreIdAndExternalId(UUID storeId, String externalId);

    List<StoreVariantListing> findByListingId(UUID listingId);

    List<StoreVariantListing> findByListingIdIn(Collection<UUID> listingIds);

    List<StoreVariantListing> findByCompanyIdAndVariantIdInAndDeletedAtIsNull(UUID companyId, Collection<UUID> variantIds);
}
