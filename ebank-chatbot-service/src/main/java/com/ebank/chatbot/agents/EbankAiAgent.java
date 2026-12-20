package com.ebank.chatbot.agents;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * Agent du CONSEILLER (/api/chat, role CONSEILLER verifie par le controleur). Il a les outils de customer-service et
 * d'ebank-service, mais pas ceux du depot Telegram. Depuis la phase 4, les bots Telegram et Discord ne l'utilisent
 * plus : un utilisateur de messagerie n'atteint jamais ces outils (voir ClientMessagingAgent).
 */
@Service
public class EbankAiAgent {

    private final ChatClient chatClient;

    public EbankAiAgent(ChatClient.Builder chatClient, ToolSets toolSets, ChatMemory chatMemory) {
        this.chatClient = chatClient
                .defaultSystem("""
                        Tu es un assistant bancaire intelligent. Tu dois répondre uniquement aux questions liées aux clients, aux comptes bancaires et aux opérations en utilisant exclusivement les outils MCP fournis. Si une question sort du domaine bancaire, refuse poliment.
                        """)
                // Outils MCP du conseiller uniquement (customer-service, ebank-service)
                .defaultToolCallbacks(toolSets.advisorTools())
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
     * Variante en streaming : les morceaux de texte sont emis au fur et a mesure par le LLM.
     */
    public Flux<String> stream(String query, String conversationId) {
        return chatClient.prompt(query)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .stream()
                .content();
    }
}
