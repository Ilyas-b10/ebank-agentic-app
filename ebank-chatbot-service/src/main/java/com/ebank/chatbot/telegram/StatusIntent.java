package com.ebank.chatbot.telegram;

import java.util.regex.Pattern;

/**
 * Demande de suivi reconnue par le code (sans LLM) : « mes demandes », « statut de ma demande », « ou en est ma
 * demande ? », « suivi »... Une demande de DEPOT (« je voudrais faire une demande de credit ») n'est pas concernee.
 * Les autres formulations passent par le LLM, qui peut appeler l'outil consulterMesDemandes.
 */
final class StatusIntent {

    private static final Pattern STATUS = Pattern.compile(
            "(^| )(mes demandes?|mes credits|mes dossiers?)( |$)"
                    + "|(^| )(statut|statuts|suivi|etat|avancement)( |$)"
                    + "|ou en (est|sont)"
                    + "|(ma|la|une) demande( de credit)? (a ete |est )?(acceptee|refusee|validee|traitee)"
                    + "|reponse (a|pour|de) ma demande"
                    + "|nouvelles de ma demande");

    private StatusIntent() {
    }

    static boolean matches(String text) {
        String n = ConfirmationIntent.normalize(text);
        return !n.isEmpty() && STATUS.matcher(n).find();
    }
}
