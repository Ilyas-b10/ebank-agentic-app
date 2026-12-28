package com.ebank.chatbot.agents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Separe les outils MCP selon le public :
 * <ul>
 *   <li>conseiller (/api/chat, role CONSEILLER) : outils de customer-service et d'ebank-service, sans les outils
 *       du depot Telegram ;</li>
 *   <li>client relie (bots) : UNIQUEMENT les outils de credit-service (depot et suivi des demandes, releves mensuels), decores pour que chatId et messageId
 *       viennent du code du bot (ToolContext) et jamais du LLM ;</li>
 *   <li>client de l'espace web (assistant Angular, role CLIENT) : les memes outils de credit-service (identite web =
 *       jeton de l'utilisateur, injecte par le meme decorateur) et les outils locaux « comptes » (WebClientAccountTools),
 *       qui interrogent ebank-service avec le jeton de l'utilisateur. Jamais les outils du conseiller.</li>
 * </ul>
 * Spring AI prefixe le nom des outils MCP (« client - connexion_outil ») en gardant les 64 derniers caracteres :
 * le nom d'origine reste donc le suffixe du nom expose.
 */
@Component
public class ToolSets {

    private static final Logger log = LoggerFactory.getLogger(ToolSets.class);

    /** Outils de credit-service reserves au client relie (a garder en phase avec CreditMcpTools et StatementMcpTools). */
    static final Set<String> CLIENT_TOOL_NAMES = Set.of(
            "preparerDemandeCredit", "confirmerDemandeCredit", "annulerDemandeCredit", "consulterMesDemandes",
            "consulterMesReleves");

    private final List<ToolCallback> advisorTools;
    private final List<ToolCallback> clientTools;
    private final List<ToolCallback> webClientTools;

    public ToolSets(ToolCallbackProvider mcpTools, ClientToolResults results) {
        this(mcpTools, results, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ToolSets(ToolCallbackProvider mcpTools, ClientToolResults results,
                    com.ebank.chatbot.webclient.WebClientAccountTools accountTools) {
        List<ToolCallback> all = Arrays.asList(mcpTools.getToolCallbacks());
        this.advisorTools = all.stream().filter(t -> !isClientTool(t)).toList();
        this.clientTools = all.stream().filter(ToolSets::isClientTool)
                .<ToolCallback>map(t -> new ToolContextInjectingCallback(t, results))
                .toList();
        if (clientTools.size() != CLIENT_TOOL_NAMES.size()) {
            log.warn("Outils du depot Telegram incomplets ({} / {}) : credit-service est-il demarre ?",
                    clientTools.size(), CLIENT_TOOL_NAMES.size());
        }
        List<ToolCallback> local = accountTools == null ? List.of() : Arrays.asList(
                org.springframework.ai.tool.method.MethodToolCallbackProvider.builder().toolObjects(accountTools).build()
                        .getToolCallbacks());
        this.webClientTools = java.util.stream.Stream.concat(clientTools.stream(), local.stream()).toList();
        log.info("Outils MCP : {} pour le conseiller, {} pour le client relie, {} pour l'assistant client web",
                advisorTools.size(), clientTools.size(), webClientTools.size());
    }

    /** Assistant de l'espace client web : outils de credit (decores) + outils locaux des comptes du client. */
    public List<ToolCallback> webClientTools() {
        return webClientTools;
    }

    public List<ToolCallback> advisorTools() {
        return advisorTools;
    }

    public List<ToolCallback> clientTools() {
        return clientTools;
    }

    /** Outil client (decore) par son nom d'origine, ex. confirmerDemandeCredit. */
    public java.util.Optional<ToolCallback> clientTool(String originalName) {
        return clientTools.stream()
                .filter(t -> t.getToolDefinition().name().equals(originalName)
                        || t.getToolDefinition().name().endsWith("_" + originalName))
                .findFirst();
    }

    static boolean isClientTool(ToolCallback tool) {
        String name = tool.getToolDefinition().name();
        return CLIENT_TOOL_NAMES.stream().anyMatch(n -> name.equals(n) || name.endsWith("_" + n));
    }
}
