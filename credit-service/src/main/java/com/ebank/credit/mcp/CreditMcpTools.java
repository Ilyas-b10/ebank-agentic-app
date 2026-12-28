package com.ebank.credit.mcp;

import com.ebank.credit.assistant.WebCreditDraftService;
import com.ebank.credit.security.WebIdentityResolver;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.telegram.CreditDraftService;
import com.ebank.credit.telegram.CreditDraftService.Confirmation;
import com.ebank.credit.telegram.CreditDraftService.DraftView;
import com.ebank.credit.telegram.CreditStatusFormatter;
import com.ebank.credit.telegram.CreditStatusService;
import com.ebank.credit.telegram.TelegramRules;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Outils MCP du depot et du suivi des demandes de credit, appeles uniquement par le chatbot (role SERVICE + azp
 * ebank-chatbot). Deux identites possibles, toujours INJECTEES par le code du chatbot (Spring AI ToolContext), retirees
 * du schema montre au LLM et ecrasees si le LLM en fournit :
 * <ul>
 *   <li><b>Telegram</b> : chatId (+ messageId) lus dans le message Telegram ; le client est celui relie au chat ;</li>
 *   <li><b>web</b> (assistant de l'espace client) : accessToken = jeton Keycloak de l'utilisateur Angular (+ messageId
 *       attribue par le chatbot) ; le jeton est verifie ici (WebIdentityResolver) et le client resolu a partir de lui.</li>
 * </ul>
 * Une seule identite par appel : les deux ensemble, ou aucune, sont refusees. Les regles (brouillon, confirmation
 * depuis un message posterieur, validation du montant et de la duree) sont les memes pour les deux canaux.
 * <p>
 * Les outils renvoient un texte destine au LLM ; les refus commencent par « REFUS : ».
 */
@Component
public class CreditMcpTools {

    /** Noms des parametres injectes par le chatbot (a garder en phase avec le decorateur cote chatbot). */
    public static final String CHAT_ID = "chatId";
    public static final String MESSAGE_ID = "messageId";
    public static final String ACCESS_TOKEN = "accessToken";

    private static final String INJECTED = "Fourni automatiquement par le systeme";

    private final CreditDraftService drafts;
    private final CreditStatusService status;
    private final WebCreditDraftService webDrafts;
    private final WebIdentityResolver webIdentity;
    private final CreditRequestService requests;
    private final TelegramRules rules;

    @Autowired
    public CreditMcpTools(CreditDraftService drafts, CreditStatusService status, WebCreditDraftService webDrafts,
                          WebIdentityResolver webIdentity, CreditRequestService requests, TelegramRules rules) {
        this.drafts = drafts;
        this.status = status;
        this.webDrafts = webDrafts;
        this.webIdentity = webIdentity;
        this.requests = requests;
        this.rules = rules;
    }

    /** Outils Telegram seuls (tests existants). */
    public CreditMcpTools(CreditDraftService drafts, CreditStatusService status) {
        this(drafts, status, null, null, null, null);
    }

    @Tool(description = """
            Prepare un BROUILLON de demande de credit pour le client connecte. Le brouillon n'est PAS une \
            demande : rien n'est enregistre tant que le client n'a pas confirme. Appelle cet outil des que tu connais \
            le montant (en MAD) et la duree (en mois), puis montre le recapitulatif au client et demande-lui de \
            confirmer explicitement. Un nouvel appel remplace le brouillon precedent.""")
    public String preparerDemandeCredit(
            @ToolParam(description = INJECTED, required = false) Long chatId,
            @ToolParam(description = INJECTED, required = false) Long messageId,
            @ToolParam(description = INJECTED, required = false) String accessToken,
            @ToolParam(description = "Montant demande en dirhams (MAD), strictement positif, 2 decimales au plus") BigDecimal montant,
            @ToolParam(description = "Duree de remboursement en mois (entier)") Integer dureeMois) {
        return run(() -> {
            DraftView draft = isWeb(chatId, accessToken)
                    ? webDrafts.prepare(webClient(accessToken), messageId, montant, dureeMois)
                    : drafts.prepare(chatId, messageId, montant, dureeMois);
            return "BROUILLON PRET (non enregistre) : montant " + money(draft.amount()) + ", duree "
                    + draft.durationMonths() + " mois. Montre ce recapitulatif au client et demande-lui de confirmer "
                    + "explicitement (oui / non). N'appelle confirmerDemandeCredit qu'apres sa reponse positive. "
                    + "Le brouillon expire sans confirmation.";
        });
    }

    @Tool(description = """
            Enregistre la demande de credit a partir du brouillon en cours du client connecte et renvoie sa reference. \
            A appeler UNIQUEMENT apres que le client a confirme explicitement le recapitulatif dans un nouveau message. \
            Le serveur refuse une confirmation dans le meme message que le brouillon.""")
    public String confirmerDemandeCredit(
            @ToolParam(description = INJECTED, required = false) Long chatId,
            @ToolParam(description = INJECTED, required = false) Long messageId,
            @ToolParam(description = INJECTED, required = false) String accessToken) {
        return run(() -> {
            Confirmation c = isWeb(chatId, accessToken)
                    ? webDrafts.confirm(webClient(accessToken), messageId)
                    : drafts.confirm(chatId, messageId);
            return (c.alreadyConfirmed() ? "DEMANDE DEJA ENREGISTREE" : "DEMANDE ENREGISTREE")
                    + " : reference " + c.reference() + " (" + money(c.amount()) + ", " + c.durationMonths()
                    + " mois), statut en attente d'etude par un conseiller. Donne la reference au client.";
        });
    }

    @Tool(description = "Abandonne le brouillon de demande de credit en cours du client connecte. Rien n'est enregistre.")
    public String annulerDemandeCredit(
            @ToolParam(description = INJECTED, required = false) Long chatId,
            @ToolParam(description = INJECTED, required = false) Long messageId,
            @ToolParam(description = INJECTED, required = false) String accessToken) {
        return run(() -> (isWeb(chatId, accessToken) ? webDrafts.cancel(webClient(accessToken)) : drafts.cancel(chatId))
                ? "BROUILLON ANNULE : aucune demande n'a ete creee."
                : "Aucun brouillon en cours : rien a annuler.");
    }

    @Tool(description = """
            Renvoie le statut des demandes de credit du client connecte (reference, montant, duree, statut, \
            motif si refusee). Uniquement ses propres demandes. A appeler des que le client demande ou en sont ses \
            demandes, leur statut ou un suivi.""")
    public String consulterMesDemandes(
            @ToolParam(description = INJECTED, required = false) Long chatId,
            @ToolParam(description = INJECTED, required = false) Long messageId,
            @ToolParam(description = INJECTED, required = false) String accessToken) {
        return run(() -> isWeb(chatId, accessToken)
                ? CreditStatusFormatter.format(requests.findByClient(webClient(accessToken)), rules.zone())
                : status.statusText(chatId));
    }

    // ------------------------------------------------------------------ signatures Telegram (avant l'identite web)

    public String preparerDemandeCredit(Long chatId, Long messageId, BigDecimal montant, Integer dureeMois) {
        return preparerDemandeCredit(chatId, messageId, null, montant, dureeMois);
    }

    public String confirmerDemandeCredit(Long chatId, Long messageId) {
        return confirmerDemandeCredit(chatId, messageId, null);
    }

    public String annulerDemandeCredit(Long chatId, Long messageId) {
        return annulerDemandeCredit(chatId, messageId, null);
    }

    public String consulterMesDemandes(Long chatId, Long messageId) {
        return consulterMesDemandes(chatId, messageId, null);
    }

    // ------------------------------------------------------------------

    /** true : identite web (jeton) ; false : identite Telegram (chat). Les deux ou aucune : refus. */
    private boolean isWeb(Long chatId, String accessToken) {
        boolean web = accessToken != null && !accessToken.isBlank();
        if (web && chatId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identité ambiguë : un seul canal par appel");
        }
        if (!web && chatId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Client non identifié");
        }
        if (web && webIdentity == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Canal web indisponible");
        }
        return web;
    }

    private Long webClient(String accessToken) {
        return webIdentity.clientId(accessToken);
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
