package com.ebank.chatbot.webclient;

import com.ebank.chatbot.agents.ClientToolResults;
import com.ebank.chatbot.agents.ToolSets;
import com.ebank.chatbot.credit.CreditServiceClient;
import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Assistant client web : identite = jeton de la requete (ToolContext), recapitulatif et confirmation par le code,
 * memoire cloisonnee par compte Keycloak.
 */
class WebClientAgentTest {

    static final String TOKEN = "jeton-client1";
    static final ObjectMapper JSON = new ObjectMapper();

    final CreditServiceClient creditService = mock(CreditServiceClient.class);
    final ChatClient chatClient = mock(ChatClient.class);
    final ChatClient.ChatClientRequestSpec spec = mock(ChatClient.ChatClientRequestSpec.class);
    final ChatClient.CallResponseSpec call = mock(ChatClient.CallResponseSpec.class);
    final ChatMemory memory = MessageWindowChatMemory.builder()
            .chatMemoryRepository(new InMemoryChatMemoryRepository()).maxMessages(20).build();
    /** Appels recus par les outils MCP simules : nom -> arguments JSON. */
    final List<String[]> mcpCalls = new ArrayList<>();
    final AtomicReference<Map<String, Object>> llmContext = new AtomicReference<>();

    Optional<PendingDraft> pending = Optional.empty();
    WebClientAgent agent;

    ToolCallback mcp(String name, String result) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name("client___credit_server_" + name).description(name)
                        .inputSchema("{\"type\":\"object\",\"properties\":{\"chatId\":{},\"messageId\":{},\"accessToken\":{}}}").build();
            }

            @Override
            public String call(String toolInput) {
                mcpCalls.add(new String[]{name, toolInput});
                return result;
            }
        };
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ToolSets toolSets = new ToolSets(() -> new ToolCallback[]{
                mcp("preparerDemandeCredit", "BROUILLON PRET"),
                mcp("confirmerDemandeCredit", "[{\"type\":\"text\",\"text\":\"\\\"DEMANDE ENREGISTREE : reference CR-2026-0042 (75 000,00 MAD, 48 mois)\\\"\"}]"),
                mcp("annulerDemandeCredit", "BROUILLON ANNULE : aucune demande n'a ete creee."),
                mcp("consulterMesDemandes", "Vous n'avez encore aucune demande")},
                new ClientToolResults());
        ChatClient.Builder builder = mock(ChatClient.Builder.class, RETURNS_SELF);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt(anyString())).thenReturn(spec);
        when(spec.toolContext(anyMap())).thenAnswer(i -> {
            llmContext.set(i.getArgument(0));
            return spec;
        });
        when(spec.advisors(any(Consumer.class))).thenReturn(spec);
        when(spec.call()).thenReturn(call);
        when(creditService.webPendingDraft(TOKEN)).thenAnswer(i -> pending);
        agent = new WebClientAgent(builder, toolSets, memory, new ClientToolResults(), creditService,
                new MessageSequence(() -> 1000L));
    }

    /** Le LLM « appelle » preparerDemandeCredit : credit-service a alors un brouillon issu de ce message. */
    void llmPreparesADraft() {
        when(call.content()).thenAnswer(i -> {
            long messageId = (Long) llmContext.get().get("messageId");
            pending = Optional.of(new PendingDraft(new BigDecimal("75000.00"), 48, messageId));
            return "OK";
        });
    }

    @Test
    void draftPreparedByTheLlmIsShownAsAFixedRecapWithButtons() {
        llmPreparesADraft();

        var reply = agent.reply("client1", TOKEN, "conv1", "Je veux 75000 MAD sur 4 ans");

        assertThat(reply.draft()).isNotNull();
        assertThat(reply.draft().amount()).isEqualByComparingTo("75000");
        assertThat(reply.text()).startsWith("**Récapitulatif de votre demande de crédit**")
                .contains("75 000,00 MAD").contains("48 mois (4 ans)").contains("Confirmer");
        assertThat(llmContext.get()).containsEntry("accessToken", TOKEN).containsEntry("messageId", 1000L)
                .doesNotContainKey("chatId");
        List<Message> remembered = memory.get(WebClientAgent.conversationId("client1", "conv1"));
        assertThat(remembered.get(remembered.size() - 1).getText()).startsWith("**Récapitulatif");
    }

    @Test
    void explicitYesConfirmsThroughTheMcpToolWithTheWebIdentityAndWithoutTheLlm() throws Exception {
        pending = Optional.of(new PendingDraft(new BigDecimal("75000.00"), 48, 999L));

        var reply = agent.reply("client1", TOKEN, "conv1", "Oui, je confirme");

        assertThat(reply.reference()).isEqualTo("CR-2026-0042");
        assertThat(reply.draft()).isNull();
        assertThat(reply.text()).contains("**enregistrée**").contains("CR-2026-0042");
        assertThat(mcpCalls).singleElement().satisfies(c -> {
            assertThat(c[0]).isEqualTo("confirmerDemandeCredit");
            JsonNode args = readTree(c[1]);
            assertThat(args.path("accessToken").asText()).isEqualTo(TOKEN);
            assertThat(args.path("messageId").asLong()).isEqualTo(1000L);
            assertThat(args.has("chatId")).isFalse();
        });
        verify(chatClient, never()).prompt(anyString());
    }

    @Test
    void explicitNoCancelsTheDraft() {
        pending = Optional.of(new PendingDraft(new BigDecimal("75000.00"), 48, 999L));

        var reply = agent.reply("client1", TOKEN, "conv1", "non");

        assertThat(reply.text()).isEqualTo(WebReplies.CANCELLED);
        assertThat(mcpCalls).extracting(c -> c[0]).containsExactly("annulerDemandeCredit");
        verify(chatClient, never()).prompt(anyString());
    }

    @Test
    void withoutPendingDraftAYesGoesToTheLlmAndNothingIsConfirmed() {
        when(call.content()).thenReturn("De quoi parlez-vous ?");

        var reply = agent.reply("client1", TOKEN, "conv1", "oui");

        assertThat(reply.text()).isEqualTo("De quoi parlez-vous ?");
        assertThat(reply.draft()).isNull();
        assertThat(mcpCalls).isEmpty();
        verify(chatClient, times(1)).prompt("oui");
    }

    @Test
    void anOlderPendingDraftKeepsItsButtons() {
        pending = Optional.of(new PendingDraft(new BigDecimal("1000.00"), 12, 10L));
        when(call.content()).thenReturn("Votre solde total est de 21 500,25 MAD.");

        var reply = agent.reply("client1", TOKEN, "conv1", "Quel est mon solde ?");

        assertThat(reply.text()).isEqualTo("Votre solde total est de 21 500,25 MAD.");
        assertThat(reply.draft()).isNotNull();
    }

    @Test
    void conversationsAreIsolatedPerKeycloakAccount() {
        assertThat(WebClientAgent.conversationId("client1", "abc")).isEqualTo("web-client-client1-abc");
        assertThat(WebClientAgent.conversationId("client2", "abc")).isNotEqualTo(WebClientAgent.conversationId("client1", "abc"));
        assertThat(WebClientAgent.conversationId("client1", "../client2 x")).isEqualTo("web-client-client1-client2x");
        assertThat(WebClientAgent.conversationId("client1", null)).isEqualTo("web-client-client1-default");
        assertThat(WebClientAgent.conversationId("client1", "x".repeat(200))).hasSize("web-client-client1-".length() + 64);
    }

    @Test
    void messageNumbersAlwaysIncrease() {
        long[] now = {5000L};
        MessageSequence sequence = new MessageSequence(() -> now[0]);
        long a = sequence.next();
        long b = sequence.next();
        now[0] = 4000L;                                   // horloge qui recule : toujours croissant
        long c = sequence.next();
        assertThat(a).isEqualTo(5000L);
        assertThat(b).isEqualTo(5001L);
        assertThat(c).isEqualTo(5002L);
    }

    @Test
    void promptKeepsTheRulesOfTheDeposit() {
        assertThat(WebClientAgent.SYSTEM_PROMPT)
                .contains("N'appelle jamais confirmerDemandeCredit dans la meme reponse que preparerDemandeCredit")
                .contains("Ne demande jamais d'identifiant client");
    }

    private static JsonNode readTree(String json) {
        try {
            return JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
