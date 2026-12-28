package com.ebank.chatbot.telegram;

import java.util.regex.Pattern;

/**
 * Demande de tous les releves mensuels reconnue par le code (sans LLM) : « mes relevés », « relevé de compte »...
 * Une demande qui precise un mois (« mon relevé de novembre ») passe par le LLM, qui remplit le parametre de l'outil.
 */
final class StatementIntent {

    private static final Pattern STATEMENTS = Pattern.compile(
            "^(?:(?:je (?:veux|voudrais|souhaite)|montre moi|affiche|donne moi|voir|consulter|envoie moi) )?"
                    + "(?:(?:voir|consulter) )?(?:tous )?(?:mes|mon|les|un)? ?releves?"
                    + "(?: (?:bancaires?|mensuels?|de comptes?))*(?: (?:svp|stp|merci|s il vous plait))?$");

    private StatementIntent() {
    }

    static boolean matches(String text) {
        return STATEMENTS.matcher(ConfirmationIntent.normalize(text)).matches();
    }
}
