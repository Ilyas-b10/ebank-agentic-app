package com.ebank.chatbot.agents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Le chatId et le messageId viennent du ToolContext (code du bot), jamais du LLM. */
class ToolContextInjectingCallbackTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SCHEMA = """
            {"type":"object","properties":{
              "chatId":{"type":"integer"},"messageId":{"type":"integer"},
              "montant":{"type":"number"},"dureeMois":{"type":"integer"}},
             "required":["chatId","messageId","montant","dureeMois"]}""";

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
    private final ToolContextInjectingCallback tool = new ToolContextInjectingCallback(mcpTool);

    @Test
    void schemaShownToTheLlmHasNoChatIdNorMessageId() throws Exception {
        JsonNode schema = JSON.readTree(tool.getToolDefinition().inputSchema());

        assertThat(schema.path("properties").fieldNames()).toIterable().containsExactlyInAnyOrder("montant", "dureeMois");
        assertThat(schema.path("required")).extracting(JsonNode::asText).containsExactlyInAnyOrder("montant", "dureeMois");
        assertThat(tool.getToolDefinition().name()).isEqualTo("client___credit_server_preparerDemandeCredit");
    }

    @Test
    void contextValuesAreInjected() throws Exception {
        tool.call("{\"montant\":50000,\"dureeMois\":60}", context(111L, 7L));

        JsonNode sent = JSON.readTree(sentToMcp.get());
        assertThat(sent.path("chatId").asLong()).isEqualTo(111L);
        assertThat(sent.path("messageId").asLong()).isEqualTo(7L);
        assertThat(sent.path("montant").asInt()).isEqualTo(50000);
    }

    @Test
    void valuesInventedByTheLlmAreOverwritten() throws Exception {
        tool.call("{\"chatId\":999,\"messageId\":100000,\"montant\":50000,\"dureeMois\":60}", context(111L, 7L));

        JsonNode sent = JSON.readTree(sentToMcp.get());
        assertThat(sent.path("chatId").asLong()).isEqualTo(111L);
        assertThat(sent.path("messageId").asLong()).isEqualTo(7L);
    }

    @Test
    void withoutContextTheMcpToolIsNeverCalled() {
        assertThat(tool.call("{\"chatId\":111,\"messageId\":7,\"montant\":1}")).startsWith("REFUS");
        assertThat(tool.call("{\"chatId\":111}", new ToolContext(Map.of()))).startsWith("REFUS");
        assertThat(tool.call("{}", new ToolContext(Map.of("chatId", "111", "messageId", "7")))).startsWith("REFUS");
        assertThat(sentToMcp.get()).isNull();
    }

    @Test
    void emptyOrInvalidArgumentsStillGetTheContext() throws Exception {
        tool.call("", context(111L, 8L));
        assertThat(JSON.readTree(sentToMcp.get()).path("chatId").asLong()).isEqualTo(111L);
        tool.call("pas du json", context(111L, 9L));
        assertThat(JSON.readTree(sentToMcp.get()).path("messageId").asLong()).isEqualTo(9L);
    }

    @Test
    void toolSetsGiveCreditToolsOnlyToTheClientAgent() {
        ToolCallback advisorTool = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name("client___customer_server_getAllCustomers")
                        .description("clients").inputSchema("{}").build();
            }

            @Override
            public String call(String toolInput) {
                return "[]";
            }
        };
        ToolSets sets = new ToolSets(() -> new ToolCallback[]{advisorTool, mcpTool}, new ClientToolResults());

        assertThat(sets.advisorTools()).extracting(t -> t.getToolDefinition().name())
                .containsExactly("client___customer_server_getAllCustomers");
        assertThat(sets.clientTools()).singleElement().isInstanceOf(ToolContextInjectingCallback.class);
        assertThat(List.copyOf(sets.clientTools())).extracting(t -> t.getToolDefinition().name())
                .containsExactly("client___credit_server_preparerDemandeCredit");
    }

    @Test
    void resultOfEachCallIsRecordedForThatChatUnderTheOriginalToolName() {
        ClientToolResults results = new ClientToolResults();
        ToolContextInjectingCallback recorded = new ToolContextInjectingCallback(mcpTool, results);

        String raw = recorded.call("{}", context(42L, 7L));

        assertThat(results.take(42L, "preparerDemandeCredit")).contains(raw);
        assertThat(results.take(42L, "preparerDemandeCredit")).as("consomme une seule fois").isEmpty();
        assertThat(results.take(43L, "preparerDemandeCredit")).as("autre chat").isEmpty();
        recorded.call("{}", null);                                                   // refuse : rien d'enregistre
        assertThat(results.take(42L, "preparerDemandeCredit")).isEmpty();
    }

    private static ToolContext context(long chatId, long messageId) {
        return new ToolContext(Map.of("chatId", chatId, "messageId", messageId));
    }
}
