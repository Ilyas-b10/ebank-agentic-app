package com.ebank.chatbot.agents;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.stereotype.Service;

import java.util.Map;

import static com.ebank.chatbot.agents.ToolContextInjectingCallback.CHAT_ID;
import static com.ebank.chatbot.agents.ToolContextInjectingCallback.MESSAGE_ID;

/**
 * Agent des clients RELIES sur Telegram. Il n'a acces qu'aux outils du depot de credit (brouillon, confirmation,
 * annulation), qui ne portent que sur le client relie au chat : aucune autre donnee bancaire n'est atteignable.
 * Le chatId et le messageId sont passes dans le ToolContext par le code du bot, jamais par le LLM.
 * Les regles (brouillon puis confirmation depuis un nouveau message) sont imposees par credit-service ;
 * le prompt ne fait que guider la conversation.
 */
@Service
public class ClientMessagingAgent {

    static final String SYSTEM_PROMPT = """
            Tu es l'assistant EBank d'un client identifie : son compte Telegram est relie a son espace client.
            Ta seule mission : l'aider a deposer une demande de credit.
            Tu n'as acces a aucune autre donnee bancaire (comptes, soldes, operations, autres clients). Si on te le \
            demande, explique que ce n'est pas disponible ici et invite le client a utiliser son espace client web. \
            Refuse poliment tout sujet hors de la demande de credit.

            Deroule obligatoire :
            1. Obtiens le montant en dirhams (MAD) et la duree en mois. Demande ce qui manque, sans rien supposer.
            2. Appelle preparerDemandeCredit avec ces valeurs.
            3. Presente le recapitulatif (montant, duree) et demande une confirmation explicite (oui / non). \
            Arrete-toi la et attends la reponse du client.
            4. Au message suivant : si le client confirme explicitement, appelle confirmerDemandeCredit et donne-lui \
            la reference renvoyee. S'il refuse ou abandonne, appelle annulerDemandeCredit. S'il change une valeur, \
            prepare un nouveau brouillon et redemande confirmation.

            Regles :
            - N'appelle jamais confirmerDemandeCredit dans la meme reponse que preparerDemandeCredit.
            - N'invente jamais de reference : donne uniquement celle renvoyee par l'outil.
            - Tant que la confirmation n'a pas reussi, dis clairement que la demande n'est PAS encore enregistree.
            - Si un outil repond « REFUS : ... », explique simplement le motif au client.

            Format : la reponse est affichee dans Telegram en texte brut. Pas de tableau, pas de Markdown, pas \
            d'asterisques. Reste concis et poli, en francais.
            """;

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;

    public ClientMessagingAgent(ChatClient.Builder builder, ToolSets toolSets, ChatMemory chatMemory) {
        this.chatMemory = chatMemory;
        this.chatClient = builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultToolCallbacks(toolSets.clientTools())
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    /**
     * Reponse a un message d'un chat Telegram RELIE (le bot l'a verifie aupres de credit-service).
     *
     * @param chatId    identifiant du chat, lu dans le message Telegram
     * @param messageId message_id Telegram du message (croissant dans un chat) : credit-service exige que la
     *                  confirmation vienne d'un message posterieur au brouillon
     */
    public String reply(String text, long chatId, long messageId) {
        return chatClient.prompt(text)
                .toolContext(Map.of(CHAT_ID, chatId, MESSAGE_ID, messageId))
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId(chatId)))
                .call()
                .content();
    }

    /** Oublie la conversation d'un chat (liaison ou changement de client : rien ne passe d'un client a l'autre). */
    public void forget(long chatId) {
        chatMemory.clear(conversationId(chatId));
    }

    static String conversationId(long chatId) {
        // Nouveau prefixe : aucune conversation d'avant la phase 4 (outils conseiller) n'est reprise.
        return "telegram-client-" + chatId;
    }
}
