package com.ebank.chatbot.agents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static com.ebank.chatbot.agents.ToolContextInjectingCallback.CHAT_ID;
import static com.ebank.chatbot.agents.ToolContextInjectingCallback.MESSAGE_ID;

/**
 * Agent des clients RELIES sur Telegram. Il n'a acces qu'aux outils du depot de credit (brouillon, confirmation,
 * annulation), qui ne portent que sur le client relie au chat : aucune autre donnee bancaire n'est atteignable.
 * Le chatId et le messageId sont passes dans le ToolContext par le code du bot, jamais par le LLM.
 * <p>
 * Le LLM ne sert qu'a comprendre la demande (montant, duree) et a appeler preparerDemandeCredit. Le recapitulatif,
 * la confirmation (« oui » / « non » sur un brouillon en attente) et la reponse hors perimetre sont geres par le
 * code (TelegramUpdateHandler) ; les regles (confirmation depuis un nouveau message) sont imposees par credit-service.
 */
@Service
public class ClientMessagingAgent {

    /** Reponse attendue du LLM pour toute demande hors perimetre ; le code la remplace par un texte fixe. */
    public static final String OUT_OF_SCOPE_MARKER = "HORS_PERIMETRE";

    static final String STATUS_TOOL = "consulterMesDemandes";
    static final String STATEMENTS_TOOL = "consulterMesReleves";

    static final String SYSTEM_PROMPT = """
            Tu es l'assistant EBank d'un client identifie : son compte Telegram est relie a son espace client.
            Ta mission : l'aider a deposer une demande de credit, a suivre ses demandes et a consulter ses releves mensuels.

            Suivi : si le client demande ou en sont ses demandes, leur statut ou une reponse, appelle consulterMesDemandes. \
            Le systeme envoie lui-meme le resultat au client : reponds seulement « OK ».

            Releves : si le client demande un releve bancaire ou mensuel, appelle consulterMesReleves (mois au format \
            AAAA-MM s'il en precise un). Le systeme envoie lui-meme le resultat : reponds seulement « OK ».

            Hors perimetre : pour TOUTE demande qui ne vise ni une demande de credit ni un releve mensuel (liste de clients, \
            comptes, soldes, operations, virements, questions generales...), reponds exactement et uniquement : \
            HORS_PERIMETRE

            Deroule :
            1. Obtiens le montant en dirhams (MAD) et la duree en mois. Demande ce qui manque, sans rien supposer. \
            Convertis les annees en mois (5 ans = 60 mois).
            2. Des que tu as les deux valeurs, appelle preparerDemandeCredit. Le systeme affiche lui-meme le \
            recapitulatif et la question de confirmation : n'ecris pas de recapitulatif, reponds seulement « OK ».
            3. Si le client modifie une valeur d'un brouillon (ex. « plutot sur 48 mois »), appelle de nouveau \
            preparerDemandeCredit avec les valeurs a jour.
            4. Si le client confirme explicitement un brouillon deja presente, appelle confirmerDemandeCredit ; \
            s'il renonce, appelle annulerDemandeCredit.

            Regles :
            - N'appelle jamais confirmerDemandeCredit dans la meme reponse que preparerDemandeCredit.
            - N'invente jamais de reference : donne uniquement celle renvoyee par l'outil.
            - Si un outil repond « REFUS : ... », explique simplement le motif au client.

            Format : texte brut pour Telegram, sans tableau, sans Markdown, sans asterisques. Concis, en francais.
            """;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final ToolSets toolSets;
    private final ClientToolResults toolResults;

    public ClientMessagingAgent(ChatClient.Builder builder, ToolSets toolSets, ChatMemory chatMemory,
                                ClientToolResults toolResults) {
        this.chatMemory = chatMemory;
        this.toolSets = toolSets;
        this.toolResults = toolResults;
        this.chatClient = builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultToolCallbacks(toolSets.clientTools())
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    /**
     * Reponse du LLM a un message d'un chat Telegram RELIE (le bot l'a verifie aupres de credit-service).
     *
     * @param chatId    identifiant du chat, lu dans le message Telegram
     * @param messageId message_id Telegram du message (croissant dans un chat) : credit-service exige que la
     *                  confirmation vienne d'un message posterieur au brouillon
     */
    public String reply(String text, long chatId, long messageId) {
        toolResults.clear(chatId);
        return chatClient.prompt(text)
                .toolContext(Map.of(CHAT_ID, chatId, MESSAGE_ID, messageId))
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId(chatId)))
                .call()
                .content();
    }

    /** Appel direct, par le code, de l'outil MCP confirmerDemandeCredit (texte renvoye par le serveur). */
    public String confirmDraft(long chatId, long messageId) {
        return callClientTool("confirmerDemandeCredit", chatId, messageId);
    }

    /** Appel direct, par le code, de l'outil MCP consulterMesDemandes (texte fixe produit par credit-service). */
    public String requestStatus(long chatId, long messageId) {
        return callClientTool(STATUS_TOOL, chatId, messageId);
    }

    /** Texte de consulterMesDemandes si le LLM l'a appele pendant le dernier reply() de ce chat. */
    public Optional<String> statusCalledByTheLlm(long chatId) {
        return toolResults.take(chatId, STATUS_TOOL).map(ClientMessagingAgent::toolText);
    }

    /** Appel direct, par le code, de l'outil MCP consulterMesReleves (texte fixe produit par credit-service). */
    public String monthlyStatements(long chatId, long messageId) {
        return callClientTool(STATEMENTS_TOOL, chatId, messageId);
    }

    /** Texte de consulterMesReleves si le LLM l'a appele pendant le dernier reply() de ce chat. */
    public Optional<String> statementsCalledByTheLlm(long chatId) {
        return toolResults.take(chatId, STATEMENTS_TOOL).map(ClientMessagingAgent::toolText);
    }

    /** Appel direct, par le code, de l'outil MCP annulerDemandeCredit. */
    public String cancelDraft(long chatId, long messageId) {
        return callClientTool("annulerDemandeCredit", chatId, messageId);
    }

    /** Ajoute a la memoire un echange traite sans le LLM, pour qu'il connaisse la suite de la conversation. */
    public void remember(long chatId, String userText, String reply) {
        chatMemory.add(conversationId(chatId), List.of(new UserMessage(userText), new AssistantMessage(reply)));
    }

    /** Remplace dans la memoire la derniere reponse du LLM par le texte reellement envoye au client. */
    public void replaceLastReply(long chatId, String reply) {
        String id = conversationId(chatId);
        List<Message> messages = new ArrayList<>(chatMemory.get(id));
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof AssistantMessage) {
                messages.set(i, new AssistantMessage(reply));
                chatMemory.clear(id);
                chatMemory.add(id, messages);
                return;
            }
        }
        chatMemory.add(id, new AssistantMessage(reply));
    }

    /** Oublie la conversation d'un chat (liaison ou changement de client : rien ne passe d'un client a l'autre). */
    public void forget(long chatId) {
        chatMemory.clear(conversationId(chatId));
    }

    static String conversationId(long chatId) {
        // Nouveau prefixe : aucune conversation d'avant la phase 4 (outils conseiller) n'est reprise.
        return "telegram-client-" + chatId;
    }

    private String callClientTool(String name, long chatId, long messageId) {
        return toolSets.clientTool(name)
                .map(tool -> toolText(tool.call("{}", new ToolContext(Map.of(CHAT_ID, chatId, MESSAGE_ID, messageId)))))
                .orElse("REFUS : service de depot momentanement indisponible");
    }

    /**
     * Texte d'un resultat d'outil MCP. Le client MCP renvoie la liste des contenus en JSON
     * ([{"type":"text","text":"\"...\""}]) et le texte de l'outil y est lui-meme une chaine JSON.
     */
    public static String toolText(String raw) {
        try {
            JsonNode node = JSON.readTree(raw);
            StringBuilder sb = new StringBuilder();
            if (node.isArray()) {
                node.forEach(c -> sb.append(unquote(c.path("text").asText(""))));
            } else if (node.isTextual()) {
                sb.append(node.asText());
            } else {
                return raw;
            }
            return sb.toString();
        } catch (Exception e) {
            return raw == null ? "" : raw;
        }
    }

    private static String unquote(String text) {
        try {
            JsonNode inner = JSON.readTree(text);
            return inner.isTextual() ? inner.asText() : text;
        } catch (Exception e) {
            return text;
        }
    }
}
