package com.ebank.chatbot.agents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.List;

/**
 * Decorateur d'un outil MCP du depot Telegram.
 * <p>
 * Spring AI 1.0 ne transmet pas le ToolContext aux outils MCP (SyncMcpToolCallback l'ignore). Ce decorateur :
 * <ol>
 *   <li>retire chatId et messageId du schema montre au LLM : il ne les voit pas et ne peut pas les choisir ;</li>
 *   <li>a l'appel, supprime toute valeur que le LLM aurait mise et injecte celles du ToolContext, renseigne par le
 *       code du bot a partir du message Telegram ;</li>
 *   <li>refuse l'appel s'il n'y a pas de contexte (appel hors d'un bot).</li>
 * </ol>
 */
public class ToolContextInjectingCallback implements ToolCallback {

    /** Cles du ToolContext et noms des parametres injectes (identiques cote credit-service). */
    public static final String CHAT_ID = "chatId";
    public static final String MESSAGE_ID = "messageId";
    static final List<String> INJECTED = List.of(CHAT_ID, MESSAGE_ID);

    static final String MISSING_CONTEXT = "REFUS : contexte de conversation manquant, l'outil ne peut pas etre utilise ici.";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ToolCallback delegate;
    private final ToolDefinition definition;
    private final ClientToolResults results;

    public ToolContextInjectingCallback(ToolCallback delegate) {
        this(delegate, null);
    }

    /** @param results si non null, recoit le resultat de chaque appel (texte fixe a renvoyer tel quel) */
    public ToolContextInjectingCallback(ToolCallback delegate, ClientToolResults results) {
        this.delegate = delegate;
        this.results = results;
        ToolDefinition original = delegate.getToolDefinition();
        this.definition = ToolDefinition.builder()
                .name(original.name())
                .description(original.description())
                .inputSchema(hideInjectedParameters(original.inputSchema()))
                .build();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    /** Sans ToolContext : refuse (jamais d'appel sans identite fournie par le bot). */
    @Override
    public String call(String toolInput) {
        return MISSING_CONTEXT;
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        Object chatId = toolContext == null ? null : toolContext.getContext().get(CHAT_ID);
        Object messageId = toolContext == null ? null : toolContext.getContext().get(MESSAGE_ID);
        if (!(chatId instanceof Long) || !(messageId instanceof Long)) {
            return MISSING_CONTEXT;
        }
        ObjectNode arguments = parseArguments(toolInput);
        INJECTED.forEach(arguments::remove);                 // valeur eventuelle du LLM : ignoree
        arguments.put(CHAT_ID, (Long) chatId);
        arguments.put(MESSAGE_ID, (Long) messageId);
        String result = delegate.call(arguments.toString());
        if (results != null) {
            results.record((Long) chatId, definition.name(), result);
        }
        return result;
    }

    static String hideInjectedParameters(String inputSchema) {
        try {
            JsonNode schema = JSON.readTree(inputSchema);
            if (schema instanceof ObjectNode object) {
                if (object.get("properties") instanceof ObjectNode properties) {
                    INJECTED.forEach(properties::remove);
                }
                if (object.get("required") instanceof ArrayNode required) {
                    ArrayNode kept = JSON.createArrayNode();
                    required.forEach(r -> {
                        if (!INJECTED.contains(r.asText())) {
                            kept.add(r);
                        }
                    });
                    object.set("required", kept);
                }
            }
            return schema.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Schema d'outil MCP illisible : " + inputSchema, e);
        }
    }

    private static ObjectNode parseArguments(String toolInput) {
        try {
            JsonNode node = toolInput == null || toolInput.isBlank() ? null : JSON.readTree(toolInput);
            return node instanceof ObjectNode object ? object : JSON.createObjectNode();
        } catch (Exception e) {
            return JSON.createObjectNode();
        }
    }
}
