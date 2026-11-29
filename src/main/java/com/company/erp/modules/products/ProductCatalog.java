package com.company.erp.modules.products;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Import API used by store integrations (system context, explicit company). Idempotent: importing the same
 * listing again updates it in place; a variant whose SKU already exists in the company (e.g. sold in another
 * store) is linked to the existing internal variant instead of creating a duplicate.
 */
public interface ProductCatalog {

    ImportResult importListing(UUID companyId, UUID storeId, String currency, ListingData listing);

    void markListingDeleted(UUID companyId, UUID storeId, String externalProductId, Instant at);

    Optional<UUID> variantIdForExternal(UUID storeId, String externalVariantId);

    record ListingData(String externalId, String handle, String title, String status, String vendor, String productType,
            String description, Instant updatedAt, List<VariantData> variants) {
    }

    record VariantData(String externalId, String sku, String title, BigDecimal price, Integer inventoryQuantity,
            String barcode, Instant updatedAt) {
    }

    record ImportResult(UUID productId, boolean productCreated, int variantsCreated, int variantsLinkedBySku) {
    }
}
