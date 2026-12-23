package com.ebank.chatbot.agents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Identite web des outils de credit : le jeton de l'utilisateur vient du ToolContext (code du controleur), jamais du
 * LLM ; une seule identite par appel ; l'identite Telegram reste inchangee.
 */
class WebIdentityInjectionTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SCHEMA = """
            {"type":"object","properties":{
              "chatId":{"type":"integer"},"messageId":{"type":"integer"},"accessToken":{"type":"string"},
              "montant":{"type":"number"},"dureeMois":{"type":"integer"}},
             "required":["montant","dureeMois"]}""";

    private final AtomicReference<String> sentToMcp = new AtomicReference<>();
    private final ToolCallback mcpTool = new ToolCallback() {
        @Override
        public ToolDefinition getToolDefinition() {
            return ToolDefinition.builder().name("client___credit_server_preparerDemandeCredit")
                    .description("brouillon").inputSchema(SCHEMA).build();
        }

        @Override
        public String call(String toolInput) {
            sentToMcp.set(toolInput);
            return "BROUILLON PRET";
        }
    };
    private final ClientToolResults results = new ClientToolResults();
    private final ToolContextInjectingCallback tool = new ToolContextInjectingCallback(mcpTool, results);

    private static ToolContext web(String token, long messageId) {
        return new ToolContext(Map.of("accessToken", token, "messageId", messageId, "webSession", "web:s1"));
    }

    @Test
    void theLlmNeverSeesTheAccessToken() throws Exception {
        JsonNode schema = JSON.readTree(tool.getToolDefinition().inputSchema());
        assertThat(schema.path("properties").fieldNames()).toIterable().containsExactlyInAnyOrder("montant", "dureeMois");
    }

    @Test
    void webContextInjectsTheUsersTokenAndOverwritesWhatTheLlmWrote() throws Exception {
        tool.call("{\"accessToken\":\"jeton-vole\",\"chatId\":999,\"messageId\":1,\"montant\":50000,\"dureeMois\":60}",
                web("jeton-de-la-requete", 1700000000123L));

        JsonNode sent = JSON.readTree(sentToMcp.get());
        assertThat(sent.path("accessToken").asText()).isEqualTo("jeton-de-la-requete");
        assertThat(sent.path("messageId").asLong()).isEqualTo(1700000000123L);
        assertThat(sent.has("chatId")).as("aucune identite Telegram en mode web").isFalse();
        assertThat(sent.path("montant").asInt()).isEqualTo(50000);
        assertThat(results.take("web:s1", "preparerDemandeCredit")).contains("BROUILLON PRET");
    }

    @Test
    void telegramContextNeverCarriesAToken() throws Exception {
        tool.call("{\"accessToken\":\"jeton-invente\",\"montant\":1000,\"dureeMois\":12}",
                new ToolContext(Map.of("chatId", 111L, "messageId", 7L)));

        JsonNode sent = JSON.readTree(sentToMcp.get());
        assertThat(sent.path("chatId").asLong()).isEqualTo(111L);
        assertThat(sent.has("accessToken")).isFalse();
        assertThat(results.take(111L, "preparerDemandeCredit")).contains("BROUILLON PRET");
    }

    @Test
    void bothIdentitiesOrAnIncompleteWebContextAreRefused() {
        Map<String, Object> both = new HashMap<>(Map.of("chatId", 111L, "messageId", 7L, "accessToken", "jeton"));
        assertThat(tool.call("{}", new ToolContext(both))).startsWith("REFUS");
        assertThat(tool.call("{}", new ToolContext(Map.of("accessToken", "jeton")))).as("sans messageId").startsWith("REFUS");
        assertThat(tool.call("{}", new ToolContext(Map.of("accessToken", " ", "messageId", 7L)))).startsWith("REFUS");
        assertThat(tool.call("{}", new ToolContext(Map.of("accessToken", 42, "messageId", 7L)))).startsWith("REFUS");
        assertThat(sentToMcp.get()).isNull();
    }
}
