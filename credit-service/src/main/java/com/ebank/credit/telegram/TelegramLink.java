package com.ebank.credit.telegram;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Liaison chat Telegram <-> client : un chat appartient a un client, un client a au plus un chat. */
@Entity
@Table(name = "telegram_link")
public class TelegramLink {

    /** Identifiant du chat Telegram, fourni par le code du bot (jamais par le LLM ni par l'utilisateur). */
    @Id
    private Long chatId;

    @Column(nullable = false, unique = true)
    private Long clientId;

    @Column(nullable = false)
    private Instant linkedAt;

    protected TelegramLink() {
    }

    public TelegramLink(Long chatId, Long clientId, Instant linkedAt) {
        this.chatId = chatId;
        this.clientId = clientId;
        this.linkedAt = linkedAt;
    }

    public Long getChatId() { return chatId; }
    public Long getClientId() { return clientId; }
    public Instant getLinkedAt() { return linkedAt; }
}
