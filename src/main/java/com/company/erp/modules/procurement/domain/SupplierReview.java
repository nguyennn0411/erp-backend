package com.company.erp.modules.procurement.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "supplier_reviews")
public class SupplierReview {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "purchase_order_id", updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "quality_rating", nullable = false, updatable = false)
    private short qualityRating;

    @Column(name = "delivery_rating", nullable = false, updatable = false)
    private short deliveryRating;

    @Column(length = 2000, updatable = false)
    private String comment;

    @Column(name = "reviewer_id", updatable = false)
    private UUID reviewerId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SupplierReview() {
    }

    public SupplierReview(UUID companyId, UUID supplierId, UUID purchaseOrderId, int quality, int delivery, String comment,
            UUID reviewerId) {
        this.companyId = companyId;
        this.supplierId = supplierId;
        this.purchaseOrderId = purchaseOrderId;
        this.qualityRating = (short) quality;
        this.deliveryRating = (short) delivery;
        this.comment = comment == null || comment.isBlank() ? null : comment.trim();
        this.reviewerId = reviewerId;
    }

    @PrePersist
    void onPersist() {
        createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSupplierId() { return supplierId; }
    public UUID getPurchaseOrderId() { return purchaseOrderId; }
    public int getQualityRating() { return qualityRating; }
    public int getDeliveryRating() { return deliveryRating; }
    public String getComment() { return comment; }
    public UUID getReviewerId() { return reviewerId; }
    public Instant getCreatedAt() { return createdAt; }
}
