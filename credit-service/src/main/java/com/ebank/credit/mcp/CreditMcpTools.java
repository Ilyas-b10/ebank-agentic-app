package com.ebank.credit.mcp;

import com.ebank.credit.telegram.CreditDraftService;
import com.ebank.credit.telegram.CreditStatusService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Outils MCP du depot et du suivi des demandes par Telegram, appeles uniquement par le chatbot (role SERVICE + azp ebank-chatbot).
 * <p>
 * chatId et messageId sont INJECTES par le code du chatbot a partir du message Telegram (Spring AI ToolContext) :
 * le chatbot les retire du schema montre au LLM et ecrase toute valeur que celui-ci fournirait. Le client est
 * toujours resolu cote serveur a partir de la liaison du chat.
 * <p>
 * Les outils renvoient un texte destine au LLM ; les refus commencent par « REFUS : ».
 */
@Component
public class CreditMcpTools {

    /** Noms des parametres injectes par le chatbot (a garder en phase avec le decorateur cote chatbot). */
    public static final String CHAT_ID = "chatId";
    public static final String MESSAGE_ID = "messageId";

    private final CreditDraftService drafts;
    private final CreditStatusService status;

    public CreditMcpTools(CreditDraftService drafts, CreditStatusService status) {
        this.drafts = drafts;
        this.status = status;
    }

    @Tool(description = """
            Prepare un BROUILLON de demande de credit pour le client relie a ce chat. Le brouillon n'est PAS une \
            demande : rien n'est enregistre tant que le client n'a pas confirme. Appelle cet outil des que tu connais \
            le montant (en MAD) et la duree (en mois), puis montre le recapitulatif au client et demande-lui de \
            confirmer explicitement. Un nouvel appel remplace le brouillon precedent.""")
    public String preparerDemandeCredit(
            @ToolParam(description = "Fourni automatiquement par le systeme") Long chatId,
            @ToolParam(description = "Fourni automatiquement par le systeme") Long messageId,
            @ToolParam(description = "Montant demande en dirhams (MAD), strictement positif, 2 decimales au plus") BigDecimal montant,
            @ToolParam(description = "Duree de remboursement en mois (entier)") Integer dureeMois) {
        return run(() -> {
            var draft = drafts.prepare(chatId, messageId, montant, dureeMois);
            return "BROUILLON PRET (non enregistre) : montant " + money(draft.amount()) + ", duree "
                    + draft.durationMonths() + " mois. Montre ce recapitulatif au client et demande-lui de confirmer "
                    + "explicitement (oui / non). N'appelle confirmerDemandeCredit qu'apres sa reponse positive. "
                    + "Le brouillon expire sans confirmation.";
        });
    }

    @Tool(description = """
            Enregistre la demande de credit a partir du brouillon en cours de ce chat et renvoie sa reference. \
            A appeler UNIQUEMENT apres que le client a confirme explicitement le recapitulatif dans un nouveau message. \
            Le serveur refuse une confirmation dans le meme message que le brouillon.""")
    public String confirmerDemandeCredit(
            @ToolParam(description = "Fourni automatiquement par le systeme") Long chatId,
            @ToolParam(description = "Fourni automatiquement par le systeme") Long messageId) {
        return run(() -> {
            var c = drafts.confirm(chatId, messageId);
            return (c.alreadyConfirmed() ? "DEMANDE DEJA ENREGISTREE" : "DEMANDE ENREGISTREE")
                    + " : reference " + c.reference() + " (" + money(c.amount()) + ", " + c.durationMonths()
                    + " mois), statut en attente d'etude par un conseiller. Donne la reference au client.";
        });
    }

    @Tool(description = "Abandonne le brouillon de demande de credit en cours de ce chat. Rien n'est enregistre.")
    public String annulerDemandeCredit(
            @ToolParam(description = "Fourni automatiquement par le systeme") Long chatId,
            @ToolParam(description = "Fourni automatiquement par le systeme") Long messageId) {
        return run(() -> drafts.cancel(chatId)
                ? "BROUILLON ANNULE : aucune demande n'a ete creee."
                : "Aucun brouillon en cours : rien a annuler.");
    }

    @Tool(description = """
            Renvoie le statut des demandes de credit du client relie a ce chat (reference, montant, duree, statut, \
            motif si refusee). Uniquement ses propres demandes. A appeler des que le client demande ou en sont ses \
            demandes, leur statut ou un suivi. Le systeme envoie lui-meme le texte renvoye au client.""")
    public String consulterMesDemandes(
            @ToolParam(description = "Fourni automatiquement par le systeme") Long chatId,
            @ToolParam(description = "Fourni automatiquement par le systeme") Long messageId) {
        return run(() -> status.statusText(chatId));
    }

    private static String run(Supplier<String> action) {
        try {
            return action.get();
        } catch (ResponseStatusException e) {
            return "REFUS : " + e.getReason();
        }
    }

    private static String money(BigDecimal amount) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(amount) + " MAD";
    }
}
