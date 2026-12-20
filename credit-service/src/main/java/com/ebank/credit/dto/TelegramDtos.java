package com.ebank.credit.dto;

import java.time.Instant;

/** DTO de la liaison Telegram. */
public final class TelegramDtos {

    private TelegramDtos() {
    }

    /** CLIENT : code a envoyer au bot avec /lier, et son expiration. */
    public record LinkCodeDto(String code, Instant expiresAt, long ttlSeconds) {
    }

    /** CLIENT : etat de la liaison de son compte. */
    public record LinkStatusDto(boolean linked, Instant linkedAt) {
    }

    /** Bot : /lier CODE recu dans le chat chatId (lu dans le message Telegram par le code du bot). */
    public record LinkChatRequest(Long chatId, String code) {
    }

    /**
     * Bot : brouillon en attente de confirmation. sourceMessageId = message_id Telegram qui l'a produit (le bot sait
     * ainsi si le brouillon vient du message en cours, pour afficher le recapitulatif fixe).
     */
    public record PendingDraftDto(boolean pending, java.math.BigDecimal amount, Integer durationMonths,
                                  Long sourceMessageId, Instant expiresAt) {
        public static PendingDraftDto none() {
            return new PendingDraftDto(false, null, null, null, null);
        }
    }

    /** Bot : le chat est-il relie ? (aucune donnee du client n'est renvoyee) */
    public record ChatLinkStatusDto(boolean linked) {
    }
}
