package com.ebank.credit.mcp;

import com.ebank.credit.security.WebIdentityResolver;
import com.ebank.credit.statements.StatementTextService;
import com.ebank.credit.telegram.TelegramLinkService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Outil MCP de consultation des releves mensuels. Memes identites que CreditMcpTools, injectees par le code du
 * chatbot et jamais par le LLM : chatId (Telegram, client relie au chat) ou accessToken (assistant web).
 */
@Component
public class StatementMcpTools {

    private static final String INJECTED = "Fourni automatiquement par le systeme";

    private final StatementTextService statements;
    private final TelegramLinkService links;
    private final WebIdentityResolver webIdentity;

    public StatementMcpTools(StatementTextService statements, TelegramLinkService links, WebIdentityResolver webIdentity) {
        this.statements = statements;
        this.links = links;
        this.webIdentity = webIdentity;
    }

    @Tool(description = """
            Renvoie les releves bancaires mensuels du client connecte (mois, compte, soldes d'ouverture et de cloture, \
            totaux des debits et des credits). Uniquement ses propres releves. A appeler des que le client demande un \
            releve de compte ou un releve mensuel.""")
    public String consulterMesReleves(
            @ToolParam(description = INJECTED, required = false) Long chatId,
            @ToolParam(description = INJECTED, required = false) Long messageId,
            @ToolParam(description = INJECTED, required = false) String accessToken,
            @ToolParam(description = "Mois voulu au format AAAA-MM ; vide pour tous les releves", required = false) String mois) {
        try {
            return statements.text(customerId(chatId, accessToken), mois);
        } catch (ResponseStatusException e) {
            return "REFUS : " + e.getReason();
        }
    }

    private Long customerId(Long chatId, String accessToken) {
        boolean web = accessToken != null && !accessToken.isBlank();
        if (web && chatId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identité ambiguë : un seul canal par appel");
        }
        if (web) {
            return webIdentity.clientId(accessToken);
        }
        if (chatId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Client non identifié");
        }
        return links.clientIdOfChat(chatId).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Compte Telegram non relié : le client doit d'abord lier son compte depuis son espace client EBank"));
    }
}
