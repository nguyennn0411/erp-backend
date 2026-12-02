package com.company.erp.modules.procurement.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.UserDirectory;
import com.company.erp.modules.procurement.domain.PurchaseOrder;
import com.company.erp.modules.procurement.domain.Supplier;
import com.company.erp.modules.procurement.domain.SupplierProduct;
import com.company.erp.modules.procurement.domain.SupplierReview;
import com.company.erp.modules.procurement.repository.PurchaseOrderRepository;
import com.company.erp.modules.procurement.repository.SupplierProductRepository;
import com.company.erp.modules.procurement.repository.SupplierRepository;
import com.company.erp.modules.procurement.repository.SupplierReviewRepository;
import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.products.ProductCatalog.VariantInfo;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

@Service
public class SupplierService {

    public record SupplierRow(UUID id, String code, String name, String email, String phone, String currency, String status,
            int paymentTermsDays, long reviews, Double qualityRating, Double deliveryRating) {
    }

    public record OfferView(UUID supplierId, String supplierCode, String supplierName, UUID variantId, String variantLabel, String sku,
            String supplierSku, BigDecimal unitPrice, String currency, Integer leadTimeDays, int minOrderQty, long version) {
    }

    public record ReviewView(UUID id, UUID purchaseOrderId, int qualityRating, int deliveryRating, String comment, String reviewerName,
            Instant createdAt) {
    }

    public record SupplierDetail(UUID id, Supplier.Profile profile, List<OfferView> products, List<ReviewView> reviews,
            Double qualityRating, Double deliveryRating, long version) {
    }

    public record OfferInput(UUID variantId, String supplierSku, BigDecimal unitPrice, String currency, Integer leadTimeDays,
            int minOrderQty) {
    }

    private final SupplierRepository suppliers;
    private final SupplierProductRepository offers;
    private final SupplierReviewRepository reviews;
    private final PurchaseOrderRepository orders;
    private final ProductCatalog catalog;
    private final UserDirectory users;
    private final AccessControl access;
    private final AuditPublisher audit;

    public SupplierService(SupplierRepository suppliers, SupplierProductRepository offers, SupplierReviewRepository reviews,
            PurchaseOrderRepository orders, ProductCatalog catalog, UserDirectory users, AccessControl access, AuditPublisher audit) {
        this.suppliers = suppliers;
        this.offers = offers;
        this.reviews = reviews;
        this.orders = orders;
        this.catalog = catalog;
        this.users = users;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupplierRow> list(String q, Supplier.Status status, Pageable pageable) {
        access.require("supplier:read");
        var page = suppliers.search(access.requireCompanyId(), q == null || q.isBlank() ? null : q.trim(), status, pageable);
        Set<UUID> ids = page.getContent().stream().map(Supplier::getId).collect(Collectors.toSet());
        Map<UUID, SupplierReviewRepository.Rating> ratings = ids.isEmpty() ? Map.of()
                : reviews.ratings(ids).stream().collect(Collectors.toMap(SupplierReviewRepository.Rating::getSupplierId, r -> r));
        return PageResponse.of(page, s -> {
            var r = ratings.get(s.getId());
            return new SupplierRow(s.getId(), s.getCode(), s.getName(), s.getEmail(), s.getPhone(), s.getCurrency(), s.getStatus().name(),
                    s.getPaymentTermsDays(), r == null ? 0 : r.getReviews(), r == null ? null : round(r.getQuality()),
                    r == null ? null : round(r.getDelivery()));
        });
    }

    @Transactional(readOnly = true)
    public SupplierDetail get(UUID id) {
        access.require("supplier:read");
        return detail(load(id));
    }

    @Transactional
    public SupplierDetail create(Supplier.Profile p) {
        access.require("supplier:create");
        UUID companyId = access.requireCompanyId();
        validate(companyId, p, new UUID(0, 0));
        Supplier s = suppliers.saveAndFlush(new Supplier(companyId, p));
        audit.record("supplier.created", "supplier", s.getId(), "Created supplier " + s.getCode() + " " + s.getName(), Map.of());
        return detail(s);
    }

    @Transactional
    public SupplierDetail update(UUID id, Supplier.Profile p, Long version) {
        access.require("supplier:update");
        Supplier s = load(id);
        checkVersion(version, s.getVersion());
        validate(s.getCompanyId(), p, s.getId());
        s.apply(p);
        suppliers.saveAndFlush(s);
        audit.record("supplier.updated", "supplier", s.getId(), "Updated supplier " + s.getCode(), Map.of("status", s.getStatus().name()));
        return detail(s);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("supplier:delete");
        Supplier s = load(id);
        if (orders.existsByCompanyIdAndSupplierId(s.getCompanyId(), s.getId())) {
            throw ErpException.unprocessable("SUPPLIER_IN_USE", "The supplier has purchase orders; deactivate it instead");
        }
        suppliers.delete(s);
        audit.record("supplier.deleted", "supplier", s.getId(), "Deleted supplier " + s.getCode(), Map.of());
    }

    // ---------------------------------------------------------------- price list (supplier mapping)

    @Transactional
    public SupplierDetail upsertOffer(UUID supplierId, OfferInput in, Long version) {
        access.require("supplier:update");
        Supplier s = load(supplierId);
        if (catalog.variants(s.getCompanyId(), List.of(in.variantId())).isEmpty()) {
            throw ErpException.badRequest("INVALID_VARIANT", "Unknown product variant");
        }
        if (in.unitPrice() == null || in.unitPrice().signum() < 0) throw ErpException.badRequest("INVALID_PRICE", "Price cannot be negative");
        SupplierProduct o = offers.findBySupplierIdAndVariantId(s.getId(), in.variantId()).orElse(null);
        boolean created = o == null;
        if (created) {
            o = new SupplierProduct(s.getCompanyId(), s.getId(), in.variantId());
        } else if (version != null) {
            checkVersion(version, o.getVersion());
        }
        o.apply(in.supplierSku(), in.unitPrice(), in.currency() == null || in.currency().isBlank() ? s.getCurrency() : in.currency(),
                in.leadTimeDays(), in.minOrderQty());
        offers.saveAndFlush(o);
        audit.record(created ? "supplier.product_added" : "supplier.product_updated", "supplier", s.getId(),
                (created ? "Added" : "Updated") + " supplier price for " + s.getCode(),
                Map.of("variantId", in.variantId(), "unitPrice", o.getUnitPrice(), "currency", o.getCurrency()));
        return detail(s);
    }

    @Transactional
    public SupplierDetail removeOffer(UUID supplierId, UUID variantId) {
        access.require("supplier:update");
        Supplier s = load(supplierId);
        offers.findBySupplierIdAndVariantId(s.getId(), variantId).ifPresent(o -> {
            offers.delete(o);
            audit.record("supplier.product_removed", "supplier", s.getId(), "Removed supplier price for " + s.getCode(),
                    Map.of("variantId", variantId));
        });
        return detail(s);
    }

    /** Who sells this variant and at what price (purchase order line suggestions). */
    @Transactional(readOnly = true)
    public List<OfferView> offersForVariant(UUID variantId) {
        if (!access.has("supplier:read")) access.require("purchase_order:create");
        UUID companyId = access.requireCompanyId();
        List<SupplierProduct> list = offers.findByCompanyIdAndVariantId(companyId, variantId);
        return views(companyId, list);
    }

    // ---------------------------------------------------------------- reviews

    @Transactional
    public SupplierDetail review(UUID supplierId, UUID purchaseOrderId, int quality, int delivery, String comment) {
        access.require("supplier:create");
        Supplier s = load(supplierId);
        if (quality < 1 || quality > 5 || delivery < 1 || delivery > 5) {
            throw ErpException.badRequest("INVALID_RATING", "Ratings are from 1 to 5");
        }
        if (purchaseOrderId != null) {
            PurchaseOrder po = orders.findByIdAndCompanyId(purchaseOrderId, s.getCompanyId())
                    .filter(o -> o.getSupplierId().equals(s.getId())).orElseThrow(() -> ErpException.notFound("purchase_order"));
            if (po.getStatus() != PurchaseOrder.Status.RECEIVED && po.getStatus() != PurchaseOrder.Status.COMPLETED
                    && po.getStatus() != PurchaseOrder.Status.PARTIALLY_RECEIVED) {
                throw ErpException.unprocessable("ORDER_NOT_RECEIVED", "Review a purchase order after goods were received");
            }
            if (reviews.existsByPurchaseOrderId(po.getId())) {
                throw ErpException.conflict("ALREADY_REVIEWED", "This purchase order was already reviewed");
            }
        }
        reviews.saveAndFlush(new SupplierReview(s.getCompanyId(), s.getId(), purchaseOrderId, quality, delivery, comment,
                CurrentUser.id()));
        audit.record("supplier.reviewed", "supplier", s.getId(), "Reviewed supplier " + s.getCode(),
                Map.of("quality", quality, "delivery", delivery));
        return detail(s);
    }

    // ----------------------------------------------------------------

    Supplier load(UUID id) {
        return suppliers.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("supplier"));
    }

    private void validate(UUID companyId, Supplier.Profile p, UUID self) {
        if (suppliers.codeTaken(companyId, p.code().trim(), self)) {
            throw ErpException.conflict("SUPPLIER_CODE_TAKEN", "Supplier code already exists in this company");
        }
    }

    private SupplierDetail detail(Supplier s) {
        List<SupplierReview> rs = reviews.findBySupplierIdOrderByCreatedAtDesc(s.getId());
        Map<UUID, String> names = users.findAllByIds(rs.stream().map(SupplierReview::getReviewerId).filter(x -> x != null).toList()).stream()
                .collect(Collectors.toMap(UserDirectory.UserSummary::id, u -> u.fullName() == null ? u.email() : u.fullName()));
        List<ReviewView> reviewViews = rs.stream().map(r -> new ReviewView(r.getId(), r.getPurchaseOrderId(), r.getQualityRating(),
                r.getDeliveryRating(), r.getComment(), names.get(r.getReviewerId()), r.getCreatedAt())).toList();
        Double quality = rs.isEmpty() ? null : round(rs.stream().mapToInt(SupplierReview::getQualityRating).average().orElse(0));
        Double delivery = rs.isEmpty() ? null : round(rs.stream().mapToInt(SupplierReview::getDeliveryRating).average().orElse(0));
        Supplier.Profile profile = new Supplier.Profile(s.getCode(), s.getName(), s.getTaxCode(), s.getEmail(), s.getPhone(), s.getAddress(),
                s.getContactName(), s.getPaymentTermsDays(), s.getCurrency(), s.getStatus(), s.getNotes());
        return new SupplierDetail(s.getId(), profile, views(s.getCompanyId(), offers.findBySupplierIdOrderByCreatedAtAsc(s.getId())),
                reviewViews, quality, delivery, s.getVersion() == null ? 0 : s.getVersion());
    }

    private List<OfferView> views(UUID companyId, List<SupplierProduct> list) {
        Map<UUID, VariantInfo> info = catalog.variants(companyId, list.stream().map(SupplierProduct::getVariantId).toList());
        Map<UUID, Supplier> ss = suppliers.findByCompanyIdAndIdIn(companyId, list.stream().map(SupplierProduct::getSupplierId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(Supplier::getId, x -> x));
        return list.stream().map(o -> {
            VariantInfo v = info.get(o.getVariantId());
            Supplier s = ss.get(o.getSupplierId());
            return new OfferView(o.getSupplierId(), s == null ? null : s.getCode(), s == null ? null : s.getName(), o.getVariantId(),
                    v == null ? null : v.label(), v == null ? null : v.sku(), o.getSupplierSku(), o.getUnitPrice(), o.getCurrency(),
                    o.getLeadTimeDays(), o.getMinOrderQty(), o.getVersion() == null ? 0 : o.getVersion());
        }).toList();
    }

    private static Double round(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static void checkVersion(Long expected, Long actual) {
        if (expected == null || actual == null || expected.longValue() != actual.longValue()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The record was modified by someone else. Reload and try again.");
        }
    }
}
