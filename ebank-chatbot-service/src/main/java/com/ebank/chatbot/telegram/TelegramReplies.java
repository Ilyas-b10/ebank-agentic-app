package com.ebank.chatbot.telegram;

import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Textes fixes du depot Telegram, produits par le code a partir du brouillon ou du resultat de l'outil MCP :
 * le LLM ne redige ni le recapitulatif, ni la demande de confirmation, ni l'accuse d'enregistrement.
 */
final class TelegramReplies {

    static final String OUT_OF_SCOPE = """
            Je gere uniquement le depot et le suivi de vos demandes de credit par Telegram. Je n'ai acces a aucune \
            autre information bancaire (clients, comptes, soldes, operations).
            Pour deposer une demande, indiquez le montant souhaite (en MAD) et la duree (en mois). \
            Pour suivre vos demandes, envoyez /demandes.""";

    static final String STATUS_UNAVAILABLE = "Le suivi de vos demandes est momentanement indisponible. "
            + "Reessayez dans quelques instants ou consultez votre espace client.";

    static final String CANCELLED = "C'est note : la demande est abandonnee, rien n'a ete enregistre. "
            + "Vous pouvez en deposer une nouvelle quand vous voulez.";

    private static final Pattern REFERENCE = Pattern.compile("CR-\\d{4}-\\d{4,}");
    private static final Pattern REFUSAL = Pattern.compile("REFUS : (.*)", Pattern.DOTALL);

    private TelegramReplies() {
    }

    static String recap(PendingDraft draft) {
        return "Recapitulatif de votre demande de credit (pas encore enregistree) :\n"
                + "- Montant : " + money(draft.amount()) + "\n"
                + "- Duree : " + duration(draft.durationMonths()) + "\n\n"
                + "Confirmez-vous cette demande ? Repondez « oui » pour l'enregistrer ou « non » pour l'abandonner.";
    }

    /** Accuse d'enregistrement a partir du texte de l'outil confirmerDemandeCredit (reference renvoyee par le serveur). */
    static String confirmed(String toolResult, PendingDraft draft) {
        Matcher ref = REFERENCE.matcher(toolResult);
        if (!toolResult.startsWith("REFUS") && ref.find()) {
            return "Votre demande de credit est enregistree.\n"
                    + "Reference : " + ref.group() + "\n"
                    + "Montant : " + money(draft.amount()) + ", duree : " + duration(draft.durationMonths()) + ".\n"
                    + "Elle est en attente d'etude par un conseiller ; vous pouvez suivre son statut dans votre espace client.";
        }
        return refused(toolResult);
    }

    static String refused(String toolResult) {
        Matcher m = REFUSAL.matcher(toolResult);
        String reason = m.find() ? m.group(1).trim() : "erreur inattendue";
        return "La demande n'a pas pu etre enregistree : " + reason;
    }

    static String money(BigDecimal amount) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        // espaces insecables (fine ou non) -> espace simple, plus lisible dans Telegram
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
