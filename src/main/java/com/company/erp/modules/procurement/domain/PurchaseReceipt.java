package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One goods receipt against a purchase order; the stock side is the linked RECEIPT stock document. */
@Entity
@Table(name = "purchase_receipts")
public class PurchaseReceipt {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "stock_document_id", nullable = false, updatable = false)
    private UUID stockDocumentId;

    /** Order currency → company base currency rate used to value the received stock. */
    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 8, updatable = false)
    private BigDecimal exchangeRate;

    @Column(name = "request_id", nullable = false, length = 100, updatable = false)
    private String requestId;

    @Column(name = "received_by", updatable = false)
    private UUID receivedBy;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected PurchaseReceipt() {
    }

    public PurchaseReceipt(UUID companyId, UUID orderId, UUID stockDocumentId, BigDecimal exchangeRate, String requestId,
            UUID receivedBy, Instant receivedAt) {
        this.companyId = companyId;
        this.orderId = orderId;
        this.stockDocumentId = stockDocumentId;
        this.exchangeRate = exchangeRate;
        this.requestId = requestId;
        this.receivedBy = receivedBy;
        this.receivedAt = receivedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public UUID getStockDocumentId() { return stockDocumentId; }
    public BigDecimal getExchangeRate() { return exchangeRate; }
    public String getRequestId() { return requestId; }
    public UUID getReceivedBy() { return receivedBy; }
    public Instant getReceivedAt() { return receivedAt; }
}
