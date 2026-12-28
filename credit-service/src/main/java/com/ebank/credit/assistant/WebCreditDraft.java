package com.ebank.credit.assistant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Brouillon de demande cree par l'assistant IA de l'espace client (identite web = jeton Keycloak du client).
 * Comme le brouillon Telegram, ce n'est PAS une demande : seule la confirmation explicite le transforme en
 * CreditRequest ; abandonne, il expire puis est purge. Table distincte de credit_draft (cle = client, pas chat).
 */
@Entity
@Table(name = "credit_web_draft")
public class WebCreditDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Un seul brouillon web par client : un nouveau brouillon remplace le precedent. */
    @Column(nullable = false, unique = true)
    private Long clientId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private int durationMonths;

    /** Numero du message (attribue par le chatbot) qui a produit le brouillon : la confirmation doit etre posterieure. */
    @Column(nullable = false)
    private Long sourceMessageId;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    /** Renseignee apres confirmation : une seconde confirmation renvoie la meme reference (idempotence). */
    private String confirmedReference;

    protected WebCreditDraft() {
    }

    public WebCreditDraft(Long clientId, BigDecimal amount, int durationMonths, Long sourceMessageId,
                          Instant createdAt, Instant expiresAt) {
        this.clientId = clientId;
        this.amount = amount;
        this.durationMonths = durationMonths;
        this.sourceMessageId = sourceMessageId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public void confirmed(String reference) {
        this.confirmedReference = reference;
    }

    public Long getId() { return id; }
    public Long getClientId() { return clientId; }
    public BigDecimal getAmount() { return amount; }
    public int getDurationMonths() { return durationMonths; }
    public Long getSourceMessageId() { return sourceMessageId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public String getConfirmedReference() { return confirmedReference; }
}
