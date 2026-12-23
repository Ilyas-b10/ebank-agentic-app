package com.ebank.chatbot.webclient;

import com.ebank.chatbot.agents.ToolContextInjectingCallback;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Locale;

/**
 * Outils « comptes » de l'assistant IA de l'espace client. Ils n'ont AUCUN parametre d'identite : le jeton de
 * l'utilisateur est lu dans le ToolContext (renseigne par le code du controleur, jamais par le LLM) et transmis a
 * ebank-service, qui ne renvoie que les comptes du titulaire du jeton. Un identifiant de compte choisi par le LLM
 * n'ouvre donc jamais le compte d'un autre client (404 -> REFUS).
 */
@Component
public class WebClientAccountTools {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;
    static final String NO_SESSION = "REFUS : session web absente, l'outil ne peut pas etre utilise ici.";

    private static final Logger log = LoggerFactory.getLogger(WebClientAccountTools.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final EbankAccountsClient accounts;

    public WebClientAccountTools(EbankAccountsClient accounts) {
        this.accounts = accounts;
    }

    @Tool(description = """
            Renvoie les comptes bancaires du client connecte : identifiant (id), type (CURRENT_ACCOUNT = compte \
            courant, SAVING_ACCOUNT = compte epargne), solde et devise, ainsi que le solde total. Uniquement ses \
            propres comptes.""")
    public String mesComptes(ToolContext toolContext) {
        String token = token(toolContext);
        if (token == null) {
            return NO_SESSION;
        }
        try {
            JsonNode mine = accounts.myAccounts(token);
            ObjectNode out = JSON.createObjectNode();
            out.put("soldeTotal", mine.path("totalBalance").asDouble());
            out.put("devise", mine.path("currency").asText("MAD"));
            ArrayNode list = out.putArray("comptes");
            mine.path("accounts").forEach(a -> list.addObject()
                    .put("id", a.path("id").asText())
                    .put("type", a.path("type").asText())
                    .put("solde", a.path("balance").asDouble())
                    .put("devise", a.path("currency").asText()));
            return out.toString();
        } catch (RuntimeException e) {
            return unavailable(e);
        }
    }

    @Tool(description = """
            Renvoie l'historique des operations d'un compte du client connecte, de la plus recente a la plus ancienne \
            (date ISO, type CREDIT = depot / DEBIT = retrait, montant, libelle). Appelle d'abord mesComptes pour \
            connaitre l'identifiant du compte.""")
    public String mesOperations(
            @ToolParam(description = "Identifiant (id) du compte, tel que renvoye par mesComptes") String compteId,
            @ToolParam(description = "CREDIT pour les depots, DEBIT pour les retraits ; vide pour tout", required = false) String type,
            @ToolParam(description = "Nombre maximum d'operations a renvoyer (20 par defaut, 100 au plus)", required = false) Integer limite,
            ToolContext toolContext) {
        String token = token(toolContext);
        if (token == null) {
            return NO_SESSION;
        }
        if (compteId == null || compteId.isBlank()) {
            return "REFUS : identifiant de compte manquant (appelle mesComptes).";
        }
        String filter = normalizeType(type);
        if ("INVALID".equals(filter)) {
            return "REFUS : type inconnu, utilise CREDIT (depots) ou DEBIT (retraits).";
        }
        int max = limite == null || limite <= 0 ? DEFAULT_LIMIT : Math.min(limite, MAX_LIMIT);
        try {
            JsonNode account = accounts.myAccount(token, compteId.trim(), filter);
            ObjectNode out = JSON.createObjectNode();
            out.put("compteId", account.path("id").asText());
            out.put("type", account.path("type").asText());
            out.put("solde", account.path("balance").asDouble());
            out.put("devise", account.path("currency").asText());
            JsonNode ops = account.path("operations");
            out.put("nombreTotal", ops.size());
            ArrayNode list = out.putArray("operations");
            for (int i = 0; i < ops.size() && i < max; i++) {
                JsonNode o = ops.get(i);
                list.addObject()
                        .put("date", o.path("operationDate").asText())
                        .put("type", o.path("type").asText())
                        .put("montant", o.path("amount").asDouble())
                        .put("libelle", o.path("description").asText(""));
            }
            return out.toString();
        } catch (EbankAccountsClient.AccountNotFoundException e) {
            return "REFUS : ce compte ne fait pas partie des comptes du client.";
        } catch (RuntimeException e) {
            return unavailable(e);
        }
    }

    /** null = tout ; CREDIT / DEBIT ; INVALID sinon. Accepte aussi depot(s) / retrait(s). */
    static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String t = java.text.Normalizer.normalize(type.trim(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
        if (t.equals("CREDIT") || t.startsWith("DEPOT")) {
            return "CREDIT";
        }
        if (t.equals("DEBIT") || t.startsWith("RETRAIT")) {
            return "DEBIT";
        }
        if (t.equals("ALL") || t.equals("TOUT") || t.equals("TOUTES")) {
            return null;
        }
        return "INVALID";
    }

    static String token(ToolContext toolContext) {
        Object token = toolContext == null ? null : toolContext.getContext().get(ToolContextInjectingCallback.ACCESS_TOKEN);
        return token instanceof String s && !s.isBlank() ? s : null;
    }

    private static String unavailable(RuntimeException e) {
        if (e instanceof HttpClientErrorException.Unauthorized) {
            return "REFUS : session expiree, le client doit se reconnecter.";
        }
        log.warn("ebank-service indisponible pour l'assistant client : {}", e.getMessage());
        return "REFUS : service des comptes momentanement indisponible.";
    }
}
