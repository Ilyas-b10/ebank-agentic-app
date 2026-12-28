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
 * Decorateur d'un outil MCP de credit-service (depot et suivi des demandes).
 * <p>
 * Spring AI 1.0 ne transmet pas le ToolContext aux outils MCP (SyncMcpToolCallback l'ignore). Ce decorateur :
 * <ol>
 *   <li>retire chatId, messageId et accessToken du schema montre au LLM : il ne les voit pas et ne peut pas les choisir ;</li>
 *   <li>a l'appel, supprime toute valeur que le LLM aurait mise et injecte celles du ToolContext, renseigne par le
 *       code : soit l'identite Telegram (chatId + messageId lus dans le message Telegram), soit l'identite web
 *       (accessToken = jeton Keycloak de l'utilisateur Angular + messageId attribue par le chatbot) ;</li>
 *   <li>refuse l'appel s'il n'y a pas de contexte, ou si les deux identites sont presentes.</li>
 * </ol>
 * credit-service verifie lui-meme le jeton web (signature, expiration, role CLIENT) avant de resoudre le client.
 */
public class ToolContextInjectingCallback implements ToolCallback {

    /** Cles du ToolContext et noms des parametres injectes (identiques cote credit-service). */
    public static final String CHAT_ID = "chatId";
    public static final String MESSAGE_ID = "messageId";
    /** Identite web : jeton Keycloak de l'utilisateur connecte a Angular (jamais montre au LLM). */
    public static final String ACCESS_TOKEN = "accessToken";
    /** Cle (non transmise a l'outil) sous laquelle les resultats d'une conversation web sont enregistres. */
    public static final String WEB_SESSION = "webSession";
    static final List<String> INJECTED = List.of(CHAT_ID, MESSAGE_ID, ACCESS_TOKEN);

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
        java.util.Map<String, Object> context = toolContext == null ? java.util.Map.of() : toolContext.getContext();
        Object chatId = context.get(CHAT_ID);
        Object messageId = context.get(MESSAGE_ID);
        Object accessToken = context.get(ACCESS_TOKEN);
        boolean telegram = chatId instanceof Long && accessToken == null;
        boolean web = chatId == null && accessToken instanceof String token && !token.isBlank();
        if (!(messageId instanceof Long) || (!telegram && !web)) {
            return MISSING_CONTEXT;
        }
        ObjectNode arguments = parseArguments(toolInput);
        INJECTED.forEach(arguments::remove);                 // valeur eventuelle du LLM : ignoree
        arguments.put(MESSAGE_ID, (Long) messageId);
        if (telegram) {
            arguments.put(CHAT_ID, (Long) chatId);
        } else {
            arguments.put(ACCESS_TOKEN, (String) accessToken);
        }
        String result = delegate.call(arguments.toString());
        if (results != null) {
            if (telegram) {
                results.record((Long) chatId, definition.name(), result);
            } else if (context.get(WEB_SESSION) instanceof String session) {
                results.record(session, definition.name(), result);
            }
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
