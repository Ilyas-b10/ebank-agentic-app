package com.ebank.chatbot.telegram;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ConfirmationIntentTest {

    @ParameterizedTest
    @ValueSource(strings = {"oui", "Oui", "OUI !", "oui.", "Oui, je confirme", "Oui je confirme !", "je confirme",
            "Confirmer", "ok", "OK merci", "d'accord", "D’accord", "c'est bon", "Oui merci", "yes", "Ouais", "Parfait",
            "Valider", "oui 👍", "Oui, vas-y", "Enregistre-la"})
    void clearYes(String text) {
        assertThat(ConfirmationIntent.of(text)).isEqualTo(ConfirmationIntent.YES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"non", "Non.", "Non, finalement j'abandonne", "Non merci", "annuler", "J'abandonne",
            "laisse tomber", "stop", "Non, je ne veux plus", "Je refuse"})
    void clearNo(String text) {
        assertThat(ConfirmationIntent.of(text)).isEqualTo(ConfirmationIntent.NO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"oui mais sur 48 mois", "Non, plutôt 70000", "oui pour 90000", "plutôt sur 4 ans",
            "Je voudrais un crédit de 80000 dirhams", "Quels sont mes comptes ?", "peut-être", "oui ou non ?",
            "Donne-moi la liste des clients et leurs comptes", ""})
    void anythingElseGoesToTheLlm(String text) {
        assertThat(ConfirmationIntent.of(text)).isEqualTo(ConfirmationIntent.OTHER);
    }
}
