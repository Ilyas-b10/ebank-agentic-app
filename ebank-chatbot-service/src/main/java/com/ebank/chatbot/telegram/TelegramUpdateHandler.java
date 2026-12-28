package com.ebank.chatbot.telegram;

import com.ebank.chatbot.agents.ClientMessagingAgent;
import com.ebank.chatbot.credit.CreditServiceClient;
import com.ebank.chatbot.credit.CreditServiceClient.CreditServiceUnavailableException;
import com.ebank.chatbot.credit.CreditServiceClient.LinkOutcome;
import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decide, par le CODE et non par le LLM, ce que le bot repond a un message Telegram :
 * <ul>
 *   <li>conversations de groupe refusees (un groupe ne doit pas pouvoir agir au nom d'un client) ;</li>
 *   <li>/start et /lier CODE traites sans LLM ;</li>
 *   <li>chat non relie : invitation a lier le compte, sans LLM ni outil, donc sans aucune donnee bancaire ;</li>
 *   <li>chat relie, brouillon en attente et reponse claire « oui » / « non » : le code appelle directement l'outil MCP
 *       de confirmation ou d'annulation (sans LLM) ; credit-service exige toujours un message posterieur au brouillon ;</li>
 *   <li>chat relie, /demandes ou demande de suivi claire (« mes demandes », « statut »...) : le code appelle directement
 *       l'outil MCP consulterMesDemandes et envoie tel quel son texte fixe (seules les demandes du client relie) ;</li>
 *   <li>chat relie, /releves ou demande claire de releves : meme principe avec l'outil consulterMesReleves ;</li>
 *   <li>chat relie, autre message : agent client (chatId injecte via ToolContext). Si ce message a produit un brouillon,
 *       le recapitulatif et la question de confirmation envoyes sont des textes fixes ; une reponse hors perimetre aussi,
 *       ainsi que le suivi si le LLM a appele consulterMesDemandes.</li>
 * </ul>
 */
@Component
public class TelegramUpdateHandler {

    private static final Logger log = LoggerFactory.getLogger(TelegramUpdateHandler.class);

    /** /commande, /commande@NomDuBot, puis les arguments. */
    private static final Pattern COMMAND = Pattern.compile("^/([A-Za-z_]+)(?:@\\w+)?\\s*(.*)$", Pattern.DOTALL);

    static final String NOT_LINKED = """
            Votre compte Telegram n'est pas relié à un client EBank : je ne peux donner accès à aucune donnée bancaire.
            Pour le relier :
            1. connectez-vous à votre espace client EBank (Mon espace) ;
            2. dans la carte Telegram, cliquez sur « Générer un code » ;
            3. envoyez-moi ici : /lier VOTRE-CODE""";

    static final String WELCOME_LINKED = """
            Bonjour ! Votre compte est relié. Je peux vous aider à déposer une demande de crédit : \
            indiquez le montant souhaité (en MAD) et la durée (en mois). Pour suivre vos demandes, envoyez /demandes. \
            Pour vos relevés mensuels, envoyez /releves.""";

    static final String LINKED = """
            Compte relié avec succès. Vous pouvez maintenant déposer une demande de crédit : \
            indiquez le montant souhaité (en MAD) et la durée (en mois). Pour suivre vos demandes, envoyez /demandes. \
            Pour vos relevés mensuels, envoyez /releves.""";

    static final String LINK_USAGE = "Envoyez /lier suivi du code affiché dans votre espace client, par exemple : /lier ABCD2345";

    static final String PRIVATE_ONLY = "Pour votre sécurité, je ne réponds qu'en conversation privée.";

    static final String UNAVAILABLE = "Le service est momentanément indisponible. Réessayez dans quelques instants.";

    /** Message Telegram tel que lu par le code du bot (jamais par le LLM). */
    public record Incoming(long chatId, long messageId, String chatType, String text) {
    }

    private final CreditServiceClient creditService;
    private final ClientMessagingAgent agent;

    public TelegramUpdateHandler(CreditServiceClient creditService, ClientMessagingAgent agent) {
        this.creditService = creditService;
        this.agent = agent;
    }

    public String handle(Incoming in) {
        if (!"private".equals(in.chatType())) {
            return PRIVATE_ONLY;
        }
        String text = in.text() == null ? "" : in.text().trim();
        try {
            Matcher command = COMMAND.matcher(text);
            if (command.matches()) {
                String name = command.group(1).toLowerCase();
                String args = command.group(2).trim();
                if (name.equals("start")) {
                    return creditService.isLinked(in.chatId()) ? WELCOME_LINKED : NOT_LINKED;
                }
                if (name.equals("lier")) {
                    return link(in.chatId(), args);
                }
                if (name.equals("demandes")) {
                    return creditService.isLinked(in.chatId()) ? status(in.chatId(), in.messageId(), text) : NOT_LINKED;
                }
                if (name.equals("releves")) {
                    return creditService.isLinked(in.chatId()) ? statements(in.chatId(), in.messageId(), text) : NOT_LINKED;
                }
            }
            if (!creditService.isLinked(in.chatId())) {
                return NOT_LINKED;
            }
            return linkedReply(in.chatId(), in.messageId(), text);
        } catch (CreditServiceUnavailableException e) {
            log.warn("credit-service indisponible pour le chat {} : {}", in.chatId(), e.getMessage());
            return UNAVAILABLE;
        }
    }

    private String linkedReply(long chatId, long messageId, String text) {
        Optional<PendingDraft> pending = creditService.pendingDraft(chatId);
        if (pending.isPresent()) {
            ConfirmationIntent intent = ConfirmationIntent.of(text);
            if (intent == ConfirmationIntent.YES) {
                String reply = TelegramReplies.confirmed(agent.confirmDraft(chatId, messageId), pending.get());
                agent.remember(chatId, text, reply);
                return reply;
            }
            if (intent == ConfirmationIntent.NO) {
                String result = agent.cancelDraft(chatId, messageId);
                String reply = result.startsWith("REFUS") ? TelegramReplies.refused(result) : TelegramReplies.CANCELLED;
                agent.remember(chatId, text, reply);
                return reply;
            }
        }

        if (StatementIntent.matches(text)) {
            return statements(chatId, messageId, text);
        }
        if (StatusIntent.matches(text)) {
            return status(chatId, messageId, text);
        }

        String reply = agent.reply(text, chatId, messageId);
        Optional<String> statusText = agent.statusCalledByTheLlm(chatId);
        if (statusText.isPresent()) {
            String fixed = statusReply(statusText.get());
            agent.replaceLastReply(chatId, fixed);
            return fixed;
        }
        Optional<String> statementsText = agent.statementsCalledByTheLlm(chatId);
        if (statementsText.isPresent()) {
            String fixed = statementsReply(statementsText.get());
            agent.replaceLastReply(chatId, fixed);
            return fixed;
        }
        Optional<PendingDraft> draftOfThisMessage = creditService.pendingDraft(chatId)
                .filter(d -> d.sourceMessageId() == messageId);
        String fixed = draftOfThisMessage.map(TelegramReplies::recap)
                .orElse(reply != null && reply.contains(ClientMessagingAgent.OUT_OF_SCOPE_MARKER)
                        ? TelegramReplies.OUT_OF_SCOPE : null);
        if (fixed != null) {
            agent.replaceLastReply(chatId, fixed);
            return fixed;
        }
        return reply;
    }

    /** Suivi des demandes : texte fixe de credit-service envoye tel quel. */
    private String status(long chatId, long messageId, String text) {
        String reply = statusReply(agent.requestStatus(chatId, messageId));
        agent.remember(chatId, text, reply);
        return reply;
    }

    /** Releves mensuels : texte fixe de credit-service envoye tel quel. */
    private String statements(long chatId, long messageId, String text) {
        String reply = statementsReply(agent.monthlyStatements(chatId, messageId));
        agent.remember(chatId, text, reply);
        return reply;
    }

    private static String statementsReply(String toolResult) {
        return toolResult.startsWith("REFUS") ? TelegramReplies.STATEMENTS_UNAVAILABLE : toolResult;
    }

    private static String statusReply(String toolResult) {
        return toolResult.startsWith("REFUS") ? TelegramReplies.STATUS_UNAVAILABLE : toolResult;
    }

    private String link(long chatId, String code) {
        if (code.isEmpty()) {
            return LINK_USAGE;
        }
        LinkOutcome outcome = creditService.link(chatId, code);
        return switch (outcome) {
            case LinkOutcome.Linked linked -> {
                agent.forget(chatId);       // rien d'une conversation precedente ne passe au client relie
                yield LINKED;
            }
            case LinkOutcome.Rejected r -> "Liaison refusée : " + orDefault(r.reason(),
                    "code invalide ou expiré. Générez un nouveau code depuis votre espace client.");
            case LinkOutcome.TooManyAttempts t -> orDefault(t.reason(), "Trop d'essais : réessayez dans quelques minutes.");
        };
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
