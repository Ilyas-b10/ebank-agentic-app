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
                Recapitulatif de votre demande de credit (pas encore enregistree) :
                - Montant : 80 000,00 MAD
                - Duree : 60 mois (5 ans)

                Confirmez-vous cette demande ? Repondez « oui » pour l'enregistrer ou « non » pour l'abandonner.""");
    }

    @Test
    void confirmationTakesTheReferenceReturnedByTheServer() {
        String reply = TelegramReplies.confirmed(
                "DEMANDE ENREGISTREE : reference CR-2026-0010 (80 000,00 MAD, 60 mois), statut en attente", draft);

        assertThat(reply).startsWith("Votre demande de credit est enregistree.\nReference : CR-2026-0010\n")
                .contains("80 000,00 MAD, duree : 60 mois (5 ans)");
    }

    @Test
    void serverRefusalIsExplainedWithoutInventingAReference() {
        String reply = TelegramReplies.confirmed("REFUS : Le brouillon a expire sans confirmation", draft);

        assertThat(reply).isEqualTo("La demande n'a pas pu etre enregistree : Le brouillon a expire sans confirmation");
        assertThat(reply).doesNotContain("CR-");
    }

    @Test
    void durationLabels() {
        assertThat(TelegramReplies.duration(6)).isEqualTo("6 mois");
        assertThat(TelegramReplies.duration(12)).isEqualTo("12 mois (1 an)");
        assertThat(TelegramReplies.duration(30)).isEqualTo("30 mois (2 ans et 6 mois)");
    }
}
