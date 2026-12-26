package com.company.erp.modules.workflow.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Open question about a product (F01 tab 05). Unanswered questions keep C2 closed. */
@Entity
@Table(name = "wf_questions")
public class Question {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "question", nullable = false, updatable = false, length = 1000)
    private String question;

    @Column(name = "asked_to", nullable = false, updatable = false, length = 100)
    private String askedTo;

    @Column(name = "asked_by")
    private UUID askedBy;

    @Column(name = "asked_at", nullable = false, updatable = false)
    private Instant askedAt;

    @Column(name = "answer", length = 2000)
    private String answer;

    @Column(name = "answered_by")
    private UUID answeredBy;

    @Column(name = "answered_at")
    private Instant answeredAt;

    /** ID in the F01 sheet it was imported from. */
    @Column(name = "external_ref", length = 60)
    private String externalRef;

    protected Question() {
    }

    public Question(UUID companyId, UUID productId, String question, String askedTo, UUID by, Instant now) {
        this.companyId = companyId;
        this.productId = productId;
        this.question = question.trim();
        this.askedTo = askedTo.trim();
        this.askedBy = by;
        this.askedAt = now;
    }

    public void importedAs(String ref) {
        this.externalRef = ref;
    }

    public void answer(String text, UUID by, Instant now) {
        this.answer = text.trim();
        this.answeredBy = by;
        this.answeredAt = now;
    }

    public String getExternalRef() { return externalRef; }

    public boolean open() {
        return answeredAt == null;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getProductId() { return productId; }
    public String getQuestion() { return question; }
    public String getAskedTo() { return askedTo; }
    public UUID getAskedBy() { return askedBy; }
    public Instant getAskedAt() { return askedAt; }
    public String getAnswer() { return answer; }
    public UUID getAnsweredBy() { return answeredBy; }
    public Instant getAnsweredAt() { return answeredAt; }
}
