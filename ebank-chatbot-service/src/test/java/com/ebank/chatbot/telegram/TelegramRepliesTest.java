package com.ebank.chatbot.telegram;

import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Textes fixes produits par le code a partir du brouillon (pas par le LLM). */
class TelegramRepliesTest {

    private final PendingDraft draft = new PendingDraft(new BigDecimal("80000.00"), 60, 10L);

    @Test
    void recapIsAFixedTextBuiltFromTheDraft() {
        assertThat(TelegramReplies.recap(draft)).isEqualTo("""
                Récapitulatif de votre demande de crédit (pas encore enregistrée) :
                - Montant : 80 000,00 MAD
                - Durée : 60 mois (5 ans)

                Confirmez-vous cette demande ? Répondez « oui » pour l'enregistrer ou « non » pour l'abandonner.""");
    }

    @Test
    void confirmationTakesTheReferenceReturnedByTheServer() {
        String reply = TelegramReplies.confirmed(
                "DEMANDE ENREGISTREE : reference CR-2026-0010 (80 000,00 MAD, 60 mois), statut en attente", draft);

        assertThat(reply).startsWith("Votre demande de crédit est enregistrée.\nRéférence : CR-2026-0010\n")
                .contains("80 000,00 MAD, durée : 60 mois (5 ans)").endsWith("Pour suivre son statut, envoyez /demandes.");
    }

    @Test
    void serverRefusalIsExplainedWithoutInventingAReference() {
        String reply = TelegramReplies.confirmed("REFUS : Le brouillon a expiré sans confirmation", draft);

        assertThat(reply).isEqualTo("La demande n'a pas pu être enregistrée : Le brouillon a expiré sans confirmation");
        assertThat(reply).doesNotContain("CR-");
    }

    /** Les textes fixes envoyes au client sont accentues (aucun mot courant sans accent). */
    @Test
    void fixedTextsAreWrittenWithAccents() {
        String all = String.join("\n", TelegramReplies.OUT_OF_SCOPE, TelegramReplies.CANCELLED,
                TelegramReplies.STATUS_UNAVAILABLE, TelegramReplies.recap(draft),
                TelegramReplies.confirmed("reference CR-2026-0001", draft), TelegramReplies.refused("REFUS : x"),
                TelegramUpdateHandler.NOT_LINKED, TelegramUpdateHandler.WELCOME_LINKED, TelegramUpdateHandler.LINKED,
                TelegramUpdateHandler.LINK_USAGE, TelegramUpdateHandler.PRIVATE_ONLY, TelegramUpdateHandler.UNAVAILABLE,
                com.ebank.chatbot.discord.DiscordBotServiceTexts.noBankData());

        assertThat(all).contains("Récapitulatif", "enregistrée", "gère", "dépôt", "Durée", "relié", "sécurité")
                .doesNotContainPattern("(?i)\\b(credit|depot|deposer|duree|recapitulatif|enregistree|relie|securite|etre|ete|gere|reessayez|generer)\\b");
    }

    @Test
    void durationLabels() {
        assertThat(TelegramReplies.duration(6)).isEqualTo("6 mois");
        assertThat(TelegramReplies.duration(12)).isEqualTo("12 mois (1 an)");
        assertThat(TelegramReplies.duration(30)).isEqualTo("30 mois (2 ans et 6 mois)");
    }
}
