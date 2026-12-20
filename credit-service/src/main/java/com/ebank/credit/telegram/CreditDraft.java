package com.ebank.credit.telegram;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Brouillon de demande Telegram. Ce n'est PAS une demande : il n'apparait nulle part (ni chez le client, ni chez le
 * conseiller, ni dans les statistiques). Seule la confirmation explicite le transforme en CreditRequest.
 * Un brouillon abandonne expire puis est purge : il ne laisse aucune trace.
 */
@Entity
@Table(name = "credit_draft")
public class CreditDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Un seul brouillon par chat : un nouveau brouillon remplace le precedent. */
    @Column(nullable = false, unique = true)
    private Long chatId;

    @Column(nullable = false)
    private Long clientId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private int durationMonths;

    /** message_id Telegram du message qui a produit le brouillon : la confirmation doit venir d'un message posterieur. */
    @Column(nullable = false)
    private Long sourceMessageId;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    /** Renseignee apres confirmation : une seconde confirmation renvoie la meme reference (idempotence). */
    private String confirmedReference;

    protected CreditDraft() {
    }

    public CreditDraft(Long chatId, Long clientId, BigDecimal amount, int durationMonths, Long sourceMessageId,
                       Instant createdAt, Instant expiresAt) {
        this.chatId = chatId;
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
    public Long getChatId() { return chatId; }
    public Long getClientId() { return clientId; }
    public BigDecimal getAmount() { return amount; }
    public int getDurationMonths() { return durationMonths; }
    public Long getSourceMessageId() { return sourceMessageId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public String getConfirmedReference() { return confirmedReference; }
}
