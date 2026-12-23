package com.ebank.chatbot.webclient;

import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Textes fixes de l'assistant web (Markdown simple), produits par le code a partir du brouillon ou du resultat de
 * l'outil MCP : le LLM ne redige ni le recapitulatif, ni la question de confirmation, ni l'accuse d'enregistrement.
 */
final class WebReplies {

    static final String CANCELLED = "C'est noté : la demande est abandonnée, **rien n'a été enregistré**. "
            + "Vous pouvez en préparer une nouvelle quand vous voulez.";

    static final String UNAVAILABLE = "Le service est momentanément indisponible. Réessayez dans quelques instants.";

    private static final Pattern REFERENCE = Pattern.compile("CR-\\d{4}-\\d{4,}");
    private static final Pattern REFUSAL = Pattern.compile("REFUS : (.*)", Pattern.DOTALL);

    private WebReplies() {
    }

    static String recap(PendingDraft draft) {
        return "**Récapitulatif de votre demande de crédit** (pas encore enregistrée) :\n"
                + "- Montant : " + money(draft.amount()) + "\n"
                + "- Durée : " + duration(draft.durationMonths()) + "\n\n"
                + "Confirmez-vous cette demande ? Cliquez sur **Confirmer** (ou répondez « oui ») pour l'enregistrer, "
                + "ou sur **Annuler** (« non ») pour l'abandonner.";
    }

    /** Reference renvoyee par le serveur, ou null si le resultat est un refus. */
    static String reference(String toolResult) {
        Matcher ref = REFERENCE.matcher(toolResult);
        return !toolResult.startsWith("REFUS") && ref.find() ? ref.group() : null;
    }

    static String confirmed(String toolResult, PendingDraft draft) {
        String reference = reference(toolResult);
        if (reference == null) {
            return refused(toolResult);
        }
        return "Votre demande de crédit est **enregistrée**.\n"
                + "- Référence : **" + reference + "**\n"
                + "- Montant : " + money(draft.amount()) + ", durée : " + duration(draft.durationMonths()) + "\n\n"
                + "Elle est en attente d'étude par un conseiller ; vous pouvez suivre son statut dans « Mes demandes ».";
    }

    static String refused(String toolResult) {
        Matcher m = REFUSAL.matcher(toolResult);
        String reason = m.find() ? m.group(1).trim() : "erreur inattendue";
        return "La demande n'a pas pu être enregistrée : " + reason;
    }

    static String money(BigDecimal amount) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(amount).replace('\u202f', ' ').replace('\u00a0', ' ') + " MAD";
    }

    static String duration(int months) {
        int years = months / 12;
        int rest = months % 12;
        if (years == 0) {
            return months + " mois";
        }
        String y = years + " an" + (years > 1 ? "s" : "");
        return months + " mois (" + (rest == 0 ? y : y + " et " + rest + " mois") + ")";
    }
}
