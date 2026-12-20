package com.ebank.credit.entities;

import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "credit_request", indexes = {
        @Index(name = "idx_credit_client", columnList = "clientId"),
        @Index(name = "idx_credit_submitted", columnList = "submittedAt")
})
public class CreditRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Reference lisible et unique, ex. CR-2026-0001. */
    @Column(nullable = false, unique = true, length = 20)
    private String reference;

    /** Identifiant du client (customer-service), toujours fourni par le serveur. */
    @Column(nullable = false)
    private Long clientId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private int durationMonths;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CreditStatus status;

    @Column(length = 500)
    private String decisionReason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Channel channel;

    @Column(nullable = false)
    private Instant submittedAt;

    private Instant decidedAt;

    /** Verrou optimiste : deux decisions concurrentes ne peuvent pas aboutir toutes les deux. */
    @Version
    private Long version;

    protected CreditRequest() {
    }

    public CreditRequest(String reference, Long clientId, BigDecimal amount, int durationMonths,
                         Channel channel, Instant submittedAt) {
        this.reference = reference;
        this.clientId = clientId;
        this.amount = amount;
        this.durationMonths = durationMonths;
        this.channel = channel;
        this.submittedAt = submittedAt;
        this.status = CreditStatus.EN_ATTENTE;
    }

    /** Applique une decision. L'appelant verifie que la demande est encore en attente. */
    public void decide(CreditStatus newStatus, String reason, Instant at) {
        this.status = newStatus;
        this.decisionReason = reason;
        this.decidedAt = at;
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public Long getClientId() { return clientId; }
    public BigDecimal getAmount() { return amount; }
    public int getDurationMonths() { return durationMonths; }
    public CreditStatus getStatus() { return status; }
    public String getDecisionReason() { return decisionReason; }
    public Channel getChannel() { return channel; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public Long getVersion() { return version; }
}
