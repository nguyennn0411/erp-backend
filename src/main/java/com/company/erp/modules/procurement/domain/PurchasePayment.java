package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/** Payment to the supplier, in the purchase order's currency. Tracking only (not an accounting entry). */
@Entity
@Table(name = "purchase_payments")
public class PurchasePayment {

    public enum Method { BANK_TRANSFER, CASH, CARD, OTHER }

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "paid_on", nullable = false, updatable = false)
    private LocalDate paidOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private Method method;

    @Column(length = 100, updatable = false)
    private String reference;

    @Column(length = 500, updatable = false)
    private String note;

    @Column(name = "recorded_by", updatable = false)
    private UUID recordedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PurchasePayment() {
    }

    public PurchasePayment(UUID companyId, UUID orderId, BigDecimal amount, LocalDate paidOn, Method method, String reference,
            String note, UUID recordedBy) {
        this.companyId = companyId;
        this.orderId = orderId;
        this.amount = amount;
        this.paidOn = paidOn;
        this.method = method;
        this.reference = reference == null || reference.isBlank() ? null : reference.trim();
        this.note = note == null || note.isBlank() ? null : note.trim();
        this.recordedBy = recordedBy;
    }

    @PrePersist
    void onPersist() {
        createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public BigDecimal getAmount() { return amount; }
    public LocalDate getPaidOn() { return paidOn; }
    public Method getMethod() { return method; }
    public String getReference() { return reference; }
    public String getNote() { return note; }
    public UUID getRecordedBy() { return recordedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
