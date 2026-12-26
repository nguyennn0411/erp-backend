package com.company.erp.modules.products;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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

    /**
     * Quantity Shopify reports for the variant, summed over the stores it is listed in (read-only mapping used to
     * compare with ERP stock; ERP does not push stock to Shopify). Variants not listed anywhere are absent.
     */
    Map<UUID, Integer> storeInventory(UUID companyId, Collection<UUID> variantIds);

    /** Ids of variants whose SKU, barcode or product name matches (for list filters), at most {@code limit}. */
    List<UUID> searchVariantIds(UUID companyId, String q, int limit);

    /** Display / validation data for variants of the company (missing ids are absent from the map). */
    Map<UUID, VariantInfo> variants(UUID companyId, Collection<UUID> variantIds);

    /** The product of each SKU the company has (keys as asked for; case does not matter); unknown SKUs are absent. */
    Map<String, UUID> productIdsBySku(UUID companyId, Collection<String> skus);

    /** Product of the company with the number of its variants that have a SKU. */
    Optional<ProductRef> product(UUID companyId, UUID productId);

    record ProductRef(UUID id, String name, int skuCount) {
    }

    record VariantInfo(UUID id, UUID productId, String productName, String sku, String title, String unit, String productStatus) {
        public String label() {
            String base = "Default".equals(title) ? productName : productName + " / " + title;
            return sku == null ? base : base + " (" + sku + ")";
        }
    }

    record ListingData(String externalId, String handle, String title, String status, String vendor, String productType,
            String description, Instant updatedAt, List<VariantData> variants) {
    }

    record VariantData(String externalId, String sku, String title, BigDecimal price, Integer inventoryQuantity,
            String barcode, Instant updatedAt) {
    }

    record ImportResult(UUID productId, boolean productCreated, int variantsCreated, int variantsLinkedBySku) {
    }
}
