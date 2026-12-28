package com.ebank.chatbot.webclient;

import com.ebank.chatbot.agents.ClientMessagingAgent;
import com.ebank.chatbot.agents.ClientToolResults;
import com.ebank.chatbot.agents.ToolSets;
import com.ebank.chatbot.credit.CreditServiceClient;
import com.ebank.chatbot.credit.CreditServiceClient.CreditServiceUnavailableException;
import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import com.ebank.chatbot.telegram.ConfirmationIntent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ebank.chatbot.agents.ToolContextInjectingCallback.ACCESS_TOKEN;
import static com.ebank.chatbot.agents.ToolContextInjectingCallback.MESSAGE_ID;
import static com.ebank.chatbot.agents.ToolContextInjectingCallback.WEB_SESSION;

/**
 * Assistant IA de l'ESPACE CLIENT web (role CLIENT). Ses outils ne voient que les donnees du client connecte :
 * <ul>
 *   <li>comptes et operations (WebClientAccountTools -> ebank-service /api/accounts/me, avec le jeton du client) ;</li>
 *   <li>demandes de credit, brouillon, confirmation, annulation (outils MCP de credit-service, identite web injectee).</li>
 * </ul>
 * L'identite est le jeton Keycloak de la requete : il est place dans le ToolContext par le code, jamais montre au
 * LLM, et verifie par les services appeles. Comme sur Telegram, le recapitulatif, la confirmation (« oui » / « non »
 * ou boutons) et l'accuse d'enregistrement sont produits par le code ; credit-service impose la confirmation depuis un
 * message posterieur au brouillon.
 */
@Service
public class WebClientAgent {

    private static final Logger log = LoggerFactory.getLogger(WebClientAgent.class);

    static final String SYSTEM_PROMPT = """
            Tu es l'assistant EBank de l'espace client web. Le client est identifie par sa session : tu n'as acces \
            qu'a SES donnees, via les outils fournis. Ne demande jamais d'identifiant client, de nom ou de mot de passe.

            Tu peux :
            - presenter ses comptes et soldes (mesComptes) ;
            - presenter ses operations, par exemple ses derniers depots ou retraits (mesOperations, apres mesComptes \
            pour connaitre l'identifiant du compte) ;
            - donner le statut de ses demandes de credit (consulterMesDemandes) ;
            - presenter ses releves bancaires mensuels (consulterMesReleves) ; le PDF est sur la page « Mes releves » ;
            - preparer une demande de credit (preparerDemandeCredit).

            Demande de credit :
            1. Obtiens le montant en dirhams (MAD) et la duree en mois. Demande ce qui manque, sans rien supposer. \
            Convertis les annees en mois (5 ans = 60 mois).
            2. Des que tu as les deux valeurs, appelle preparerDemandeCredit. Le systeme affiche lui-meme le \
            recapitulatif et les boutons de confirmation : n'ecris pas de recapitulatif, reponds seulement « OK ».
            3. Si le client modifie une valeur, appelle de nouveau preparerDemandeCredit avec les valeurs a jour.
            4. N'appelle jamais confirmerDemandeCredit dans la meme reponse que preparerDemandeCredit. N'appelle \
            confirmerDemandeCredit que si le client confirme explicitement un brouillon deja presente ; s'il renonce, \
            appelle annulerDemandeCredit.

            Regles :
            - Utilise uniquement les donnees renvoyees par les outils ; n'invente jamais de compte, de montant ni de reference.
            - Si un outil repond « REFUS : ... », explique simplement le motif au client.
            - Tu ne peux pas faire de virement ni modifier un compte : indique la page « Mes comptes » de l'espace client.
            - Hors du domaine bancaire du client (autres clients, questions generales...), refuse poliment.

            Format : Markdown simple (listes, gras, tableaux pour plusieurs operations), montants en MAD, en francais, concis.
            """;

    static final String CONFIRM_TOOL = "confirmerDemandeCredit";
    static final String CANCEL_TOOL = "annulerDemandeCredit";

    /** Reponse de l'assistant : texte (Markdown), brouillon a confirmer (boutons) et reference creee, le cas echeant. */
    public record Reply(String text, PendingDraft draft, String reference) {
    }

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final ToolSets toolSets;
    private final ClientToolResults toolResults;
    private final CreditServiceClient creditService;
    private final MessageSequence sequence;

    public WebClientAgent(ChatClient.Builder builder, ToolSets toolSets, ChatMemory chatMemory,
                          ClientToolResults toolResults, CreditServiceClient creditService, MessageSequence sequence) {
        this.chatMemory = chatMemory;
        this.toolSets = toolSets;
        this.toolResults = toolResults;
        this.creditService = creditService;
        this.sequence = sequence;
        this.chatClient = builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultToolCallbacks(toolSets.webClientTools())
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    /**
     * @param username       compte Keycloak du jeton (cloisonne la memoire de conversation par client)
     * @param accessToken    jeton de la requete, transmis aux outils via le ToolContext uniquement
     * @param conversationId identifiant choisi par le navigateur, toujours prefixe par le compte Keycloak
     */
    public Reply reply(String username, String accessToken, String conversationId, String text) {
        String conversation = conversationId(username, conversationId);
        String session = "web:" + conversation;
        String query = text == null ? "" : text.trim();
        long messageId = sequence.next();
        Map<String, Object> context = Map.of(ACCESS_TOKEN, accessToken, MESSAGE_ID, messageId, WEB_SESSION, session);

        Optional<PendingDraft> pending = pendingDraft(accessToken);
        if (pending.isPresent()) {
            ConfirmationIntent intent = ConfirmationIntent.of(query);
            if (intent == ConfirmationIntent.YES) {
                String result = callTool(CONFIRM_TOOL, context);
                String reply = WebReplies.confirmed(result, pending.get());
                remember(conversation, query, reply);
                return new Reply(reply, null, WebReplies.reference(result));
            }
            if (intent == ConfirmationIntent.NO) {
                String result = callTool(CANCEL_TOOL, context);
                String reply = result.startsWith("REFUS") ? WebReplies.refused(result) : WebReplies.CANCELLED;
                remember(conversation, query, reply);
                return new Reply(reply, null, null);
            }
        }

        toolResults.clear(session);
        String reply = chatClient.prompt(query)
                .toolContext(context)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversation))
                .call()
                .content();
        toolResults.clear(session);

        Optional<PendingDraft> draftOfThisMessage = pendingDraft(accessToken)
                .filter(d -> d.sourceMessageId() == messageId);
        if (draftOfThisMessage.isPresent()) {
            String recap = WebReplies.recap(draftOfThisMessage.get());
            replaceLastReply(conversation, recap);
            return new Reply(recap, draftOfThisMessage.get(), null);
        }
        // Brouillon d'un message precedent toujours en attente : les boutons restent proposes.
        return new Reply(reply, pendingDraft(accessToken).orElse(null), null);
    }

    /** Oublie une conversation web du client (nouvelle conversation dans Angular). */
    public void forget(String username, String conversationId) {
        chatMemory.clear(conversationId(username, conversationId));
    }

    /** Memoire cloisonnee par compte Keycloak : un client ne peut jamais reprendre la conversation d'un autre. */
    static String conversationId(String username, String requested) {
        String clean = requested == null ? "" : requested.replaceAll("[^A-Za-z0-9_-]", "");
        if (clean.length() > 64) {
            clean = clean.substring(0, 64);
        }
        return "web-client-" + username + "-" + (clean.isEmpty() ? "default" : clean);
    }

    private Optional<PendingDraft> pendingDraft(String accessToken) {
        try {
            return creditService.webPendingDraft(accessToken);
        } catch (CreditServiceUnavailableException e) {
            log.warn("Brouillon web indisponible : {}", e.getMessage());
            return Optional.empty();
        }
    }

    private String callTool(String name, Map<String, Object> context) {
        return toolSets.clientTool(name)
                .map(tool -> ClientMessagingAgent.toolText(tool.call("{}", new ToolContext(context))))
                .orElse("REFUS : service de dépôt momentanément indisponible");
    }

    private void remember(String conversation, String userText, String reply) {
        chatMemory.add(conversation, List.of(new UserMessage(userText), new AssistantMessage(reply)));
    }

    private void replaceLastReply(String conversation, String reply) {
        List<Message> messages = new ArrayList<>(chatMemory.get(conversation));
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof AssistantMessage) {
                messages.set(i, new AssistantMessage(reply));
                chatMemory.clear(conversation);
                chatMemory.add(conversation, messages);
                return;
            }
        }
        chatMemory.add(conversation, new AssistantMessage(reply));
    }
}
