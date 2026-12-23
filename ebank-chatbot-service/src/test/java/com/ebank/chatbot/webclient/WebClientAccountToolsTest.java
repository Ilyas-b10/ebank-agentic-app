package com.ebank.chatbot.webclient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Outils comptes de l'assistant client : le jeton de la requete est la seule identite transmise a ebank-service. */
class WebClientAccountToolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final EbankAccountsClient client = mock(EbankAccountsClient.class);
    private final WebClientAccountTools tools = new WebClientAccountTools(client);
    private final ToolContext context = new ToolContext(Map.of("accessToken", "jeton-client1", "messageId", 1L));

    @Test
    void accountsOfTheTokenOwner() throws Exception {
        when(client.myAccounts("jeton-client1")).thenReturn(JSON.readTree("""
                {"totalBalance":21500.25,"currency":"MAD","count":2,"accounts":[
                 {"id":"C1","type":"CURRENT_ACCOUNT","balance":1500.25,"currency":"MAD","customerId":1},
                 {"id":"S1","type":"SAVING_ACCOUNT","balance":20000,"currency":"MAD","customerId":1}]}"""));

        JsonNode out = JSON.readTree(tools.mesComptes(context));

        assertThat(out.path("soldeTotal").asDouble()).isEqualTo(21500.25);
        assertThat(out.path("comptes")).hasSize(2);
        assertThat(out.path("comptes").get(0).path("id").asText()).isEqualTo("C1");
        assertThat(out.path("comptes").get(0).has("customerId")).as("pas d'identifiant client pour le LLM").isFalse();
    }

    @Test
    void operationsAreFilteredAndLimited() throws Exception {
        when(client.myAccount("jeton-client1", "C1", "CREDIT")).thenReturn(JSON.readTree("""
                {"id":"C1","type":"CURRENT_ACCOUNT","balance":10,"currency":"MAD","operations":[
                 {"id":3,"operationDate":"2026-01-03T10:00:00Z","amount":30,"type":"CREDIT","description":"c"},
                 {"id":2,"operationDate":"2026-01-02T10:00:00Z","amount":20,"type":"CREDIT","description":"b"},
                 {"id":1,"operationDate":"2026-01-01T10:00:00Z","amount":10,"type":"CREDIT","description":"a"}]}"""));

        JsonNode out = JSON.readTree(tools.mesOperations("C1", "dépôts", 2, context));

        assertThat(out.path("nombreTotal").asInt()).isEqualTo(3);
        assertThat(out.path("operations")).hasSize(2);
        assertThat(out.path("operations").get(0).path("montant").asDouble()).isEqualTo(30);
    }

    @Test
    void anotherClientsAccountIsRefused() {
        when(client.myAccount("jeton-client1", "X9", null)).thenThrow(new EbankAccountsClient.AccountNotFoundException());

        assertThat(tools.mesOperations("X9", null, null, context)).startsWith("REFUS : ce compte ne fait pas partie");
    }

    @Test
    void withoutSessionNothingIsCalled() {
        assertThat(tools.mesComptes(new ToolContext(Map.of()))).isEqualTo(WebClientAccountTools.NO_SESSION);
        assertThat(tools.mesComptes(null)).isEqualTo(WebClientAccountTools.NO_SESSION);
        assertThat(tools.mesOperations("C1", null, null, new ToolContext(Map.of("chatId", 1L)))).isEqualTo(WebClientAccountTools.NO_SESSION);
        verify(client, never()).myAccounts(anyString());
        verify(client, never()).myAccount(anyString(), anyString(), any());
    }

    @Test
    void typeAliases() {
        assertThat(WebClientAccountTools.normalizeType(null)).isNull();
        assertThat(WebClientAccountTools.normalizeType("tout")).isNull();
        assertThat(WebClientAccountTools.normalizeType("credit")).isEqualTo("CREDIT");
        assertThat(WebClientAccountTools.normalizeType("Dépôt")).isEqualTo("CREDIT");
        assertThat(WebClientAccountTools.normalizeType("retraits")).isEqualTo("DEBIT");
        assertThat(WebClientAccountTools.normalizeType("virement")).isEqualTo("INVALID");
        assertThat(tools.mesOperations("C1", "virement", null, context)).startsWith("REFUS : type inconnu");
    }
}
