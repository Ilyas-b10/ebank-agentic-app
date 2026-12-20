package com.ebank.chatbot.agents;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;

@Service
public class EbankAiAgent {

    /** Consigne de format ajoutee aux reponses envoyees sur Telegram et Discord. */
    static final String MESSAGING_FORMAT_INSTRUCTIONS = """
            Format de la reponse : elle sera affichee dans une messagerie (Telegram ou Discord) qui \
            n'affiche pas les tableaux Markdown. N'utilise jamais de tableau ni de lignes avec des \
            barres verticales (|). Presente les donnees sous forme de listes a puces, un element par puce, \
            avec ses champs sur la meme ligne, par exemple :
            - Mohamed (ID 1) : mohamed@gmail.com
            - Compte courant 01032b57... : 14 200 MAD
            Reste concis.
            """;

    /** Consigne supplementaire pour Telegram : le bot envoie du texte brut (sans parse_mode). */
    static final String TELEGRAM_PLAIN_TEXT_INSTRUCTIONS = """
            Telegram affiche le texte brut : n'utilise pas de gras (pas d'asterisques ** autour des mots).
            """;

    /** Messagerie a laquelle la reponse est destinee. */
    public enum MessagingApp { TELEGRAM, DISCORD }

    private final ChatClient chatClient;

    public EbankAiAgent(ChatClient.Builder chatClient, ToolCallbackProvider tools, ChatMemory chatMemory) {
        this.chatClient = chatClient
                .defaultSystem("""
                        Tu es un assistant bancaire intelligent. Tu dois répondre uniquement aux questions liées aux clients, aux comptes bancaires et aux opérations en utilisant exclusivement les outils MCP fournis. Si une question sort du domaine bancaire, refuse poliment.
                        """)
                // Spring AI 1.0.0 : un ToolCallbackProvider (outils MCP) se passe a defaultToolCallbacks(...).
                // (defaultTools(...) n'accepte un ToolCallbackProvider qu'a partir de Spring AI 2.0)
                .defaultToolCallbacks(tools)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    public String chat(String query, String conversationId) {
        return chatClient.prompt(query)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .content();
    }

    /**
     * Variante acceptant un Prompt complet (plusieurs messages, options du modele...).
     * Le system prompt, les outils MCP et la memoire par defaut restent appliques.
     */
    public String chat(Prompt prompt, String conversationId) {
        return chatClient.prompt(prompt)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .content();
    }

    /**
     * Pour les bots Telegram et Discord uniquement : leurs clients n'affichent pas les tableaux
     * Markdown, donc une consigne systeme supplementaire demande des listes a puces.
     * La consigne s'ajoute au system prompt par defaut et n'est pas enregistree dans la memoire
     * (MessageChatMemoryAdvisor ne garde que le message utilisateur). /api/chat et le front ne sont pas concernes.
     * Pour Telegram, une consigne "pas de gras" est ajoutee en plus.
     */
    public String chatForMessagingApp(String query, String conversationId, MessagingApp app) {
        String instructions = app == MessagingApp.TELEGRAM
                ? MESSAGING_FORMAT_INSTRUCTIONS + TELEGRAM_PLAIN_TEXT_INSTRUCTIONS
                : MESSAGING_FORMAT_INSTRUCTIONS;
        Prompt prompt = new Prompt(List.of(
                new SystemMessage(instructions),
                new UserMessage(query)));
        return chat(prompt, conversationId);
    }

    /**
     * Variante en streaming : les morceaux de texte sont emis au fur et a mesure par le LLM.
     */
    public Flux<String> stream(String query, String conversationId) {
        return chatClient.prompt(query)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .stream()
                .content();
    }
}
