package com.ebank.chatbot.telegram;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Reponse du client a un recapitulatif, reconnue par le code (pas par le LLM) quand un brouillon est en attente.
 * Volontairement stricte : seul un « oui » ou un « non » sans ambiguite est traite directement ; un message qui
 * modifie la demande (« oui mais sur 48 mois », « non, plutot 70000 ») ou autre chose part au LLM.
 */
public enum ConfirmationIntent {
    YES, NO, OTHER;

    private static final String POLITE = "(?: (?:merci|svp|stp|s il vous plait|s il te plait|bien sur|absolument|parfait|"
            + "c est bon|c est ok|ca marche|tout a fait|exactement))*";

    private static final Pattern YES_PATTERN = Pattern.compile("^(?:oui|ouais|ouii+|yes|ok|okay|d accord|daccord|"
            + "je confirme|confirme|confirmer|confirmation|confirmee?|je valide|valide|valider|"
            + "c est bon|c est ok|ca marche|parfait|exactement|tout a fait|bien sur|absolument|go|vas y|allez y|"
            + "enregistre|enregistrer|enregistre la|enregistrez|envoie|envoyez)"
            + "(?: (?:oui|je confirme|confirme|je valide|valide|d accord|ok|vas y|allez y|enregistre la|enregistrez la))*"
            + POLITE + "$");

    private static final Pattern NO_PATTERN = Pattern.compile("^(?:non|nan|no|nope|annule|annuler|annulez|annulation|"
            + "j abandonne|abandonne|abandonner|abandon|laisse tomber|laissez tomber|stop|pas maintenant|"
            + "je ne confirme pas|je refuse|refuse)"
            + "(?: (?:merci|finalement|j abandonne|abandonne|annule|annulez|laisse tomber|laissez tomber|je ne veux plus|"
            + "pas maintenant|ca ira|je prefere pas|je prefere ne pas))*"
            + POLITE + "$");

    public static ConfirmationIntent of(String text) {
        String n = normalize(text);
        if (n.isEmpty() || n.chars().anyMatch(Character::isDigit)) {
            return OTHER;                       // un chiffre = une valeur (montant, duree) : le LLM s'en charge
        }
        if (YES_PATTERN.matcher(n).matches()) {
            return YES;
        }
        if (NO_PATTERN.matcher(n).matches()) {
            return NO;
        }
        return OTHER;
    }

    /** Minuscules, sans accents, ponctuation et emojis remplaces par des espaces. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return noAccents.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }
}
