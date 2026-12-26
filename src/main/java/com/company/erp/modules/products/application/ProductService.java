package com.company.erp.modules.products.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.products.domain.Product;
import com.company.erp.modules.products.domain.ProductBrand;
import com.company.erp.modules.products.domain.ProductCategory;
import com.company.erp.modules.products.domain.ProductVariant;
import com.company.erp.modules.products.domain.StoreProductListing;
import com.company.erp.modules.products.domain.StoreVariantListing;
import com.company.erp.modules.products.repository.ProductBrandRepository;
import com.company.erp.modules.products.repository.ProductCategoryRepository;
import com.company.erp.modules.products.repository.ProductRepository;
import com.company.erp.modules.products.repository.ProductVariantRepository;
import com.company.erp.modules.products.repository.StoreProductListingRepository;
import com.company.erp.modules.products.repository.StoreVariantListingRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;

@Service
public class ProductService implements ProductCatalog {

    public record ProductRow(UUID id, String name, String vendor, String productType, String status, String source,
            int variantCount, List<String> skus, int storeCount, String categoryName, String brandName, Instant updatedAt) {
    }

    public record VariantListingView(UUID storeId, String storeName, String externalId, String title, BigDecimal price,
            String currency, Integer inventoryQuantity, boolean deleted) {
    }

    public record VariantView(UUID id, String sku, String title, String barcode, String unit, long version,
            List<VariantListingView> listings) {
    }

    public record ListingView(UUID storeId, String storeName, String externalId, String handle, String title, String status,
            Instant externalUpdatedAt, boolean deleted) {
    }

    public record ProductDetail(UUID id, String name, String description, String vendor, String productType, String status,
            String source, UUID categoryId, String categoryName, UUID brandId, String brandName, List<VariantView> variants,
            List<ListingView> listings, long version, Instant createdAt, Instant updatedAt) {
    }

    public record ProductInput(String name, String description, String vendor, String productType, Product.Status status,
            UUID categoryId, UUID brandId) {
    }

    public record VariantInput(String sku, String title, String barcode, String unit) {
    }

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final StoreProductListingRepository listings;
    private final StoreVariantListingRepository variantListings;
    private final ProductCategoryRepository categories;
    private final ProductBrandRepository brands;
    private final StoreDirectory stores;
    private final AccessControl access;
    private final AuditPublisher audit;

    public ProductService(ProductRepository products, ProductVariantRepository variants, StoreProductListingRepository listings,
            StoreVariantListingRepository variantListings, ProductCategoryRepository categories, ProductBrandRepository brands,
            StoreDirectory stores, AccessControl access, AuditPublisher audit) {
        this.products = products;
        this.variants = variants;
        this.listings = listings;
        this.variantListings = variantListings;
        this.categories = categories;
        this.brands = brands;
        this.stores = stores;
        this.access = access;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- UI API

    @Transactional(readOnly = true)
    public PageResponse<ProductRow> list(String q, Product.Status status, UUID storeId, UUID categoryId, UUID brandId,
            Pageable pageable) {
        access.require("product:read");
        UUID companyId = access.requireCompanyId();
        var page = products.search(companyId, q == null || q.isBlank() ? null : q.trim(), status, storeId, categoryId, brandId,
                pageable);
        List<UUID> ids = page.getContent().stream().map(Product::getId).toList();
        Map<UUID, List<ProductVariant>> vs = variants.findByCompanyIdAndProductIdIn(companyId, ids).stream()
                .collect(Collectors.groupingBy(ProductVariant::getProductId));
        Map<UUID, Set<UUID>> storeSets = new HashMap<>();
        listings.findByCompanyIdAndProductIdIn(companyId, ids).stream().filter(l -> l.getDeletedAt() == null)
                .forEach(l -> storeSets.computeIfAbsent(l.getProductId(), k -> new HashSet<>()).add(l.getStoreId()));
        Map<UUID, String> categoryNames = categories.findByCompanyIdOrderByNameAsc(companyId).stream()
                .collect(Collectors.toMap(ProductCategory::getId, ProductCategory::getName));
        Map<UUID, String> brandNames = brands.findByCompanyIdOrderByNameAsc(companyId).stream()
                .collect(Collectors.toMap(ProductBrand::getId, ProductBrand::getName));
        return PageResponse.of(page, p -> {
            List<ProductVariant> list = vs.getOrDefault(p.getId(), List.of());
            return new ProductRow(p.getId(), p.getName(), p.getVendor(), p.getProductType(), p.getStatus().name(), p.getSource().name(),
                    list.size(), list.stream().map(ProductVariant::getSku).filter(s -> s != null).limit(5).toList(),
                    storeSets.getOrDefault(p.getId(), Set.of()).size(), categoryNames.get(p.getCategoryId()),
                    brandNames.get(p.getBrandId()), p.getUpdatedAt());
        });
    }

    @Transactional(readOnly = true)
    public ProductDetail get(UUID id) {
        access.require("product:read");
        return detail(load(id));
    }

    @Transactional
    public ProductDetail create(ProductInput in, List<VariantInput> variantInputs) {
        access.require("product:create");
        UUID companyId = access.requireCompanyId();
        if (variantInputs == null || variantInputs.isEmpty()) {
            throw ErpException.badRequest("VARIANT_REQUIRED", "A product needs at least one variant");
        }
        checkClassification(companyId, in.categoryId(), in.brandId());
        Set<String> skus = new HashSet<>();
        for (VariantInput v : variantInputs) {
            String sku = normalizeSku(v.sku());
            if (sku == null) continue;
            if (!skus.add(sku.toLowerCase())) throw ErpException.conflict("SKU_TAKEN", "Duplicate SKU " + sku);
            requireFreeSku(companyId, sku, null);
        }
        Product p = new Product(companyId, in.name(), Product.Source.INTERNAL);
        p.update(in.name(), in.description(), in.vendor(), in.productType(), in.status());
        p.classify(in.categoryId(), in.brandId());
        products.save(p);
        for (VariantInput v : variantInputs) {
            ProductVariant variant = new ProductVariant(companyId, p.getId(), v.sku(), v.title(), v.barcode());
            variant.update(normalizeSku(v.sku()), v.title(), v.barcode(), v.unit());
            variants.save(variant);
        }
        variants.flush();
        audit.record("product.created", "product", p.getId(), "Created product " + p.getName(),
                Map.of("variants", variantInputs.size()));
        return detail(p);
    }

    @Transactional
    public ProductDetail update(UUID id, ProductInput in, Long version) {
        access.require("product:update");
        Product p = load(id);
        if (version == null || version.longValue() != p.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The product was modified by someone else. Reload and try again.");
        }
        checkClassification(p.getCompanyId(), in.categoryId(), in.brandId());
        p.update(in.name(), in.description(), in.vendor(), in.productType(), in.status());
        p.classify(in.categoryId(), in.brandId());
        products.saveAndFlush(p);
        audit.record("product.updated", "product", p.getId(), "Updated product " + p.getName(), Map.of());
        return detail(p);
    }

    @Transactional
    public ProductDetail addVariant(UUID productId, VariantInput in) {
        access.require("product:update");
        Product p = load(productId);
        String sku = normalizeSku(in.sku());
        if (sku != null) requireFreeSku(p.getCompanyId(), sku, null);
        ProductVariant v = new ProductVariant(p.getCompanyId(), p.getId(), sku, in.title(), in.barcode());
        v.update(sku, in.title(), in.barcode(), in.unit());
        variants.saveAndFlush(v);
        audit.record("product.variant_added", "product", p.getId(), "Added variant " + v.getTitle() + " to " + p.getName(),
                sku == null ? Map.of() : Map.of("sku", sku));
        return detail(p);
    }

    @Transactional
    public ProductDetail updateVariant(UUID productId, UUID variantId, VariantInput in, Long version) {
        access.require("product:update");
        Product p = load(productId);
        ProductVariant v = variants.findByIdAndCompanyId(variantId, p.getCompanyId())
                .filter(x -> x.getProductId().equals(p.getId())).orElseThrow(() -> ErpException.notFound("variant"));
        if (version == null || version.longValue() != v.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The variant was modified by someone else. Reload and try again.");
        }
        String sku = normalizeSku(in.sku());
        if (sku != null) requireFreeSku(p.getCompanyId(), sku, v.getId());
        String before = v.getSku();
        v.update(sku, in.title(), in.barcode(), in.unit());
        variants.saveAndFlush(v);
        Map<String, Object> details = new HashMap<>();
        details.put("skuBefore", before);
        details.put("skuAfter", sku);
        audit.record("product.variant_updated", "product", p.getId(), "Updated variant " + v.getTitle() + " of " + p.getName(),
                details);
        return detail(p);
    }

    /** Variant picker for catalog, inventory and purchasing screens. */
    @Transactional(readOnly = true)
    public List<VariantInfo> lookup(String q) {
        if (!access.has("product:read") && !access.hasAnyScope("inventory:read") && !access.has("purchase_request:create")) {
            access.require("product:read");
        }
        UUID companyId = access.requireCompanyId();
        List<ProductVariant> found = variants.lookup(companyId, q == null ? "" : q.trim(), PageRequest.of(0, 20));
        Map<UUID, VariantInfo> info = variants(companyId, found.stream().map(ProductVariant::getId).toList());
        return found.stream().map(v -> info.get(v.getId())).filter(i -> i != null).toList();
    }

    // ---------------------------------------------------------------- ProductCatalog (system import)

    @Override
    @Transactional
    public ImportResult importListing(UUID companyId, UUID storeId, String currency, ListingData data) {
        StoreProductListing listing = listings.findByStoreIdAndExternalId(storeId, data.externalId()).orElse(null);
        boolean created = false;
        Product product;
        if (listing != null) {
            product = products.findByIdAndCompanyId(listing.getProductId(), companyId).orElseThrow();
        } else {
            // Attach to an existing internal product when one of the variants is already known by SKU (multi-store).
            product = data.variants().stream().map(VariantData::sku).filter(s -> s != null && !s.isBlank())
                    .map(sku -> variants.findBySku(companyId, sku.trim())).flatMap(Optional::stream).findFirst()
                    .flatMap(v -> products.findByIdAndCompanyId(v.getProductId(), companyId)).orElse(null);
            if (product == null) {
                product = new Product(companyId, blankTo(data.title(), "(untitled)"), Product.Source.SHOPIFY);
                product.update(blankTo(data.title(), "(untitled)"), data.description(), data.vendor(), data.productType(),
                        mapStatus(data.status()));
                products.save(product);
                created = true;
            }
            listing = new StoreProductListing(companyId, storeId, product.getId(), data.externalId());
        }
        listing.apply(data.handle(), data.title(), data.status(), data.updatedAt());
        listings.save(listing);

        int variantsCreated = 0;
        int linkedBySku = 0;
        Set<String> seen = new HashSet<>();
        for (VariantData v : data.variants()) {
            seen.add(v.externalId());
            StoreVariantListing vl = variantListings.findByStoreIdAndExternalId(storeId, v.externalId()).orElse(null);
            if (vl == null) {
                ProductVariant variant = null;
                if (v.sku() != null && !v.sku().isBlank()) {
                    variant = variants.findBySku(companyId, v.sku().trim()).orElse(null);
                    if (variant != null) linkedBySku++;
                }
                if (variant == null) {
                    variant = variants.save(new ProductVariant(companyId, product.getId(), v.sku(), v.title(), v.barcode()));
                    variantsCreated++;
                } else {
                    variant.fillMissing(v.barcode());
                }
                vl = new StoreVariantListing(companyId, storeId, listing.getId(), variant.getId(), v.externalId());
            }
            vl.apply(v.sku(), v.title(), v.price(), currency, v.inventoryQuantity(), v.updatedAt());
            variantListings.save(vl);
        }
        // variants removed in Shopify stay mapped (history, orders) but are flagged
        Instant now = Instant.now();
        for (StoreVariantListing existing : variantListings.findByListingId(listing.getId())) {
            if (!seen.contains(existing.getExternalId()) && existing.getDeletedAt() == null) {
                existing.markDeleted(now);
                variantListings.save(existing);
            }
        }
        return new ImportResult(product.getId(), created, variantsCreated, linkedBySku);
    }

    @Override
    @Transactional
    public void markListingDeleted(UUID companyId, UUID storeId, String externalProductId, Instant at) {
        listings.findByStoreIdAndExternalId(storeId, externalProductId).filter(l -> l.getCompanyId().equals(companyId)).ifPresent(l -> {
            l.markDeleted(at);
            listings.save(l);
            variantListings.findByListingId(l.getId()).forEach(v -> {
                v.markDeleted(at);
                variantListings.save(v);
            });
        });
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> variantIdForExternal(UUID storeId, String externalVariantId) {
        if (externalVariantId == null) return Optional.empty();
        return variantListings.findByStoreIdAndExternalId(storeId, externalVariantId).map(StoreVariantListing::getVariantId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, VariantInfo> variants(UUID companyId, Collection<UUID> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) return Map.of();
        List<ProductVariant> vs = variants.findByCompanyIdAndIdIn(companyId, Set.copyOf(variantIds));
        Map<UUID, Product> ps = products.findByCompanyIdAndIdIn(companyId,
                vs.stream().map(ProductVariant::getProductId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Product::getId, x -> x));
        Map<UUID, VariantInfo> out = new HashMap<>();
        for (ProductVariant v : vs) {
            Product p = ps.get(v.getProductId());
            if (p == null) continue;
            out.put(v.getId(), new VariantInfo(v.getId(), p.getId(), p.getName(), v.getSku(), v.getTitle(), v.getUnit(),
                    p.getStatus().name()));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, UUID> productIdsBySku(UUID companyId, Collection<String> skus) {
        Map<String, UUID> bySku = new java.util.HashMap<>();
        for (ProductVariant v : variants.findBySkus(companyId, skus.stream().map(s -> s.toLowerCase(java.util.Locale.ROOT)).toList())) {
            bySku.put(v.getSku().toLowerCase(java.util.Locale.ROOT), v.getProductId());
        }
        Map<String, UUID> found = new java.util.HashMap<>();
        for (String s : skus) {
            UUID p = bySku.get(s.toLowerCase(java.util.Locale.ROOT));
            if (p != null) found.put(s, p);
        }
        return found;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductRef> product(UUID companyId, UUID productId) {
        return products.findByIdAndCompanyId(productId, companyId).map(p -> new ProductRef(p.getId(), p.getName(),
                (int) variants.findByCompanyIdAndProductIdOrderByTitleAsc(companyId, p.getId()).stream().filter(v -> v.getSku() != null).count()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> searchVariantIds(UUID companyId, String q, int limit) {
        return variants.lookup(companyId, q == null ? "" : q.trim(), PageRequest.of(0, limit)).stream().map(ProductVariant::getId).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Integer> storeInventory(UUID companyId, Collection<UUID> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) return Map.of();
        Map<UUID, Integer> out = new HashMap<>();
        for (StoreVariantListing l : variantListings.findByCompanyIdAndVariantIdInAndDeletedAtIsNull(companyId, Set.copyOf(variantIds))) {
            if (l.getInventoryQuantity() != null) out.merge(l.getVariantId(), l.getInventoryQuantity(), Integer::sum);
        }
        return out;
    }

    // ----------------------------------------------------------------

    private void checkClassification(UUID companyId, UUID categoryId, UUID brandId) {
        if (categoryId != null && categories.findByIdAndCompanyId(categoryId, companyId).isEmpty()) {
            throw ErpException.badRequest("INVALID_CATEGORY", "Unknown category");
        }
        if (brandId != null && brands.findByIdAndCompanyId(brandId, companyId).isEmpty()) {
            throw ErpException.badRequest("INVALID_BRAND", "Unknown brand");
        }
    }

    private void requireFreeSku(UUID companyId, String sku, UUID self) {
        variants.findBySku(companyId, sku).filter(v -> !v.getId().equals(self)).ifPresent(v -> {
            throw ErpException.conflict("SKU_TAKEN", "SKU " + sku + " already exists in this company");
        });
    }

    private static String normalizeSku(String sku) {
        return sku == null || sku.isBlank() ? null : sku.trim();
    }

    private ProductDetail detail(Product p) {
        UUID companyId = p.getCompanyId();
        List<ProductVariant> vs = variants.findByCompanyIdAndProductIdOrderByTitleAsc(companyId, p.getId());
        List<StoreProductListing> ls = listings.findByCompanyIdAndProductIdIn(companyId, List.of(p.getId()));
        List<StoreVariantListing> vls = ls.isEmpty() ? List.of()
                : variantListings.findByListingIdIn(ls.stream().map(StoreProductListing::getId).toList());
        Set<UUID> storeIds = new HashSet<>();
        ls.forEach(l -> storeIds.add(l.getStoreId()));
        Map<UUID, StoreDirectory.StoreInfo> storeIdx = stores.findAll(companyId, storeIds);
        Map<UUID, List<VariantListingView>> byVariant = new HashMap<>();
        for (StoreVariantListing vl : vls) {
            var s = storeIdx.get(vl.getStoreId());
            byVariant.computeIfAbsent(vl.getVariantId(), k -> new ArrayList<>()).add(new VariantListingView(vl.getStoreId(),
                    s == null ? null : s.name(), vl.getExternalId(), vl.getTitle(), vl.getPrice(), vl.getCurrency(),
                    vl.getInventoryQuantity(), vl.getDeletedAt() != null));
        }
        List<VariantView> variantViews = vs.stream().map(v -> new VariantView(v.getId(), v.getSku(), v.getTitle(), v.getBarcode(),
                v.getUnit(), v.getVersion() == null ? 0 : v.getVersion(), byVariant.getOrDefault(v.getId(), List.of()))).toList();
        List<ListingView> listingViews = ls.stream().map(l -> {
            var s = storeIdx.get(l.getStoreId());
            return new ListingView(l.getStoreId(), s == null ? null : s.name(), l.getExternalId(), l.getHandle(), l.getTitle(),
                    l.getStatus(), l.getExternalUpdatedAt(), l.getDeletedAt() != null);
        }).toList();
        String categoryName = p.getCategoryId() == null ? null
                : categories.findByIdAndCompanyId(p.getCategoryId(), companyId).map(ProductCategory::getName).orElse(null);
        String brandName = p.getBrandId() == null ? null
                : brands.findByIdAndCompanyId(p.getBrandId(), companyId).map(ProductBrand::getName).orElse(null);
        return new ProductDetail(p.getId(), p.getName(), p.getDescription(), p.getVendor(), p.getProductType(), p.getStatus().name(),
                p.getSource().name(), p.getCategoryId(), categoryName, p.getBrandId(), brandName, variantViews, listingViews,
                p.getVersion() == null ? 0 : p.getVersion(), p.getCreatedAt(), p.getUpdatedAt());
    }

    private Product load(UUID id) {
        return products.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("product"));
    }

    private static Product.Status mapStatus(String shopifyStatus) {
        if (shopifyStatus == null) return Product.Status.ACTIVE;
        return switch (shopifyStatus.toUpperCase()) {
            case "DRAFT" -> Product.Status.DRAFT;
            case "ARCHIVED" -> Product.Status.ARCHIVED;
            default -> Product.Status.ACTIVE;
        };
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }
}
