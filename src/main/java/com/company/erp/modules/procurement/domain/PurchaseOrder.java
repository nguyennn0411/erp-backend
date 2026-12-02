package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.BaseEntity;

/**
 * DRAFT → ORDERED → PARTIALLY_RECEIVED → RECEIVED → COMPLETED (received and fully paid). CANCELLED from DRAFT or
 * ORDERED while nothing was received. Money is in the order's own currency; never summed across currencies.
 */
@Entity
@Table(name = "purchase_orders")
public class PurchaseOrder extends BaseEntity {

    public enum Status { DRAFT, ORDERED, PARTIALLY_RECEIVED, RECEIVED, COMPLETED, CANCELLED }

    public enum PaymentStatus { UNPAID, PARTIAL, PAID }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30, updatable = false)
    private String number;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    @Column(name = "expected_date")
    private LocalDate expectedDate;

    @Column(length = 2000)
    private String notes;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal total = BigDecimal.ZERO;

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "ordered_by")
    private UUID orderedBy;

    @Column(name = "ordered_at")
    private Instant orderedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected PurchaseOrder() {
    }

    public PurchaseOrder(UUID companyId, String number, UUID requestId, UUID createdBy) {
        this.companyId = companyId;
        this.number = number;
        this.requestId = requestId;
        this.createdBy = createdBy;
    }

    public void edit(UUID supplierId, UUID warehouseId, String currency, LocalDate expectedDate, String notes) {
        requireStatus(Status.DRAFT);
        this.supplierId = supplierId;
        this.warehouseId = warehouseId;
        this.currency = currency.trim().toUpperCase();
        this.expectedDate = expectedDate;
        this.notes = notes == null || notes.isBlank() ? null : notes.trim();
    }

    public void setTotal(BigDecimal total) {
        requireStatus(Status.DRAFT);
        this.total = total;
    }

    public void place(UUID by, Instant at) {
        requireStatus(Status.DRAFT);
        if (total.signum() <= 0) throw ErpException.unprocessable("EMPTY_ORDER", "The order has no value");
        status = Status.ORDERED;
        orderedBy = by;
        orderedAt = at;
    }

    public void cancel(boolean anythingReceived) {
        if ((status != Status.DRAFT && status != Status.ORDERED) || anythingReceived) {
            throw ErpException.unprocessable("INVALID_STATUS", "Only draft or ordered purchase orders with nothing received can be cancelled");
        }
        if (paidAmount.signum() > 0) throw ErpException.unprocessable("ORDER_PAID", "Payments were recorded on this order");
        status = Status.CANCELLED;
    }

    public void received(boolean complete, Instant at) {
        if (status != Status.ORDERED && status != Status.PARTIALLY_RECEIVED) {
            throw ErpException.unprocessable("INVALID_STATUS", "Goods can only be received on an ordered purchase order");
        }
        status = complete ? Status.RECEIVED : Status.PARTIALLY_RECEIVED;
        completeIfDone(at);
    }

    public void paid(BigDecimal amount, Instant at) {
        if (status == Status.DRAFT || status == Status.CANCELLED || status == Status.COMPLETED) {
            throw ErpException.unprocessable("INVALID_STATUS", "Payments can only be recorded on an ordered purchase order");
        }
        if (amount.signum() <= 0) throw ErpException.badRequest("INVALID_AMOUNT", "Amount must be positive");
        if (paidAmount.add(amount).compareTo(total) > 0) {
            throw ErpException.unprocessable("OVERPAYMENT", "Payment exceeds the outstanding amount " + outstanding() + " " + currency);
        }
        paidAmount = paidAmount.add(amount);
        paymentStatus = paidAmount.compareTo(total) >= 0 ? PaymentStatus.PAID : PaymentStatus.PARTIAL;
        completeIfDone(at);
    }

    private void completeIfDone(Instant at) {
        if (status == Status.RECEIVED && paymentStatus == PaymentStatus.PAID) {
            status = Status.COMPLETED;
            completedAt = at;
        }
    }

    public void requireStatus(Status expected) {
        if (status != expected) {
            throw ErpException.unprocessable("INVALID_STATUS",
                    "The purchase order is " + status.name().toLowerCase() + " (expected " + expected.name().toLowerCase() + ")");
        }
    }

    public BigDecimal outstanding() { return total.subtract(paidAmount); }
    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getSupplierId() { return supplierId; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getRequestId() { return requestId; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
    public LocalDate getExpectedDate() { return expectedDate; }
    public String getNotes() { return notes; }
    public BigDecimal getTotal() { return total; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public UUID getCreatedBy() { return createdBy; }
    public UUID getOrderedBy() { return orderedBy; }
    public Instant getOrderedAt() { return orderedAt; }
    public Instant getCompletedAt() { return completedAt; }
}
