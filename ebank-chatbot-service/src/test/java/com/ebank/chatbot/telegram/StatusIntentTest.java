package com.ebank.chatbot.telegram;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class StatusIntentTest {

    @ParameterizedTest
    @ValueSource(strings = {"Mes demandes", "mes demandes ?", "Où en est ma demande ?", "Où en sont mes demandes",
            "Statut de ma demande", "Quel est le statut de ma demande CR-2026-0010 ?", "suivi",
            "Ma demande a été acceptée ?", "Est-ce que ma demande est refusée ?", "Des nouvelles de ma demande ?",
            "Je veux voir mes crédits", "État de mon dossier"})
    void followUpQuestionsAreRecognisedByTheCode(String text) {
        assertThat(StatusIntent.matches(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Je voudrais faire une demande de crédit", "Je voudrais un crédit de 80000 dirhams",
            "sur 5 ans", "oui", "Donne-moi la liste des clients et leurs comptes", "Bonjour", ""})
    void depositAndOtherMessagesAreNot(String text) {
        assertThat(StatusIntent.matches(text)).isFalse();
    }
}
