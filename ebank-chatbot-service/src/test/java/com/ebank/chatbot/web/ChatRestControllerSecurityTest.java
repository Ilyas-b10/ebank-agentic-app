package com.ebank.chatbot.web;

import com.ebank.chatbot.agents.EbankAiAgent;
import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import com.ebank.chatbot.security.SecurityConfig;
import com.ebank.chatbot.webclient.WebClientAgent;
import com.ebank.security.KeycloakJwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/chat : conseiller comme avant, client vers son propre assistant (identite = jeton). */
@WebMvcTest(value = ChatRestController.class, properties = "spring.cloud.config.enabled=false")
@Import(SecurityConfig.class)
class ChatRestControllerSecurityTest {

    @Autowired MockMvc mvc;
    @MockitoBean EbankAiAgent advisorAgent;
    @MockitoBean WebClientAgent clientAgent;
    @MockitoBean JwtDecoder jwtDecoder;

    static RequestPostProcessor token(String username, String tokenValue, String... roles) {
        return jwt().jwt(j -> j.tokenValue(tokenValue).claim("preferred_username", username)
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(KeycloakJwt::realmRoles);
    }

    @Test
    void advisorStillUsesTheAdvisorAgentAsBefore() throws Exception {
        when(advisorAgent.chat("Liste des clients", "abc")).thenReturn("3 clients");

        mvc.perform(post("/api/chat").with(token("conseiller1", "t-adv", "CONSEILLER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"Liste des clients\",\"conversationId\":\"abc\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.response").value("3 clients"))
                .andExpect(jsonPath("$.conversationId").value("abc"));
        mvc.perform(get("/api/chat/stream").param("query", "x").with(token("conseiller1", "t-adv", "CONSEILLER")))
                .andExpect(status().isOk());
        verify(clientAgent, never()).reply(any(), any(), any(), any());
    }

    @Test
    void clientGetsItsOwnAssistantWithTheRequestTokenAsIdentity() throws Exception {
        when(clientAgent.reply("client1", "t-client1", "conv1", "Mes comptes ?"))
                .thenReturn(new WebClientAgent.Reply("Vous avez 2 comptes.", null, null));

        mvc.perform(post("/api/chat").with(token("client1", "t-client1", "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"Mes comptes ?\",\"conversationId\":\"conv1\",\"clientId\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.response").value("Vous avez 2 comptes."))
                .andExpect(jsonPath("$.pendingDraft").doesNotExist());
        verify(advisorAgent, never()).chat(anyString(), anyString());
    }

    @Test
    void pendingDraftAndReferenceAreReturnedForTheButtons() throws Exception {
        when(clientAgent.reply(eq("client1"), eq("t-client1"), any(), any()))
                .thenReturn(new WebClientAgent.Reply("**Récapitulatif**", new PendingDraft(new BigDecimal("75000.00"), 48, 1L), null));

        mvc.perform(get("/api/chat").param("query", "75000 sur 48 mois").with(token("client1", "t-client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingDraft.amount").value(75000.00))
                .andExpect(jsonPath("$.pendingDraft.durationMonths").value(48));
    }

    @Test
    void clientCannotStreamNorReachTheAdvisorAgent() throws Exception {
        mvc.perform(get("/api/chat/stream").param("query", "Liste des clients").with(token("client1", "t", "CLIENT")))
                .andExpect(status().isForbidden());
        verify(advisorAgent, never()).stream(anyString(), anyString());
    }

    @Test
    void anonymousAndServiceAccountsAreRejected() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/chat").with(token("service-account-ebank-chatbot", "t", "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void emptyClientMessageIs400AndForgetIsForTheClient() throws Exception {
        mvc.perform(post("/api/chat").with(token("client1", "t", "CLIENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/chat").param("conversationId", "conv1").with(token("client1", "t", "CLIENT")))
                .andExpect(status().isNoContent());
        verify(clientAgent).forget("client1", "conv1");
        mvc.perform(delete("/api/chat").with(token("conseiller1", "t", "CONSEILLER"))).andExpect(status().isForbidden());
    }

    @Test
    void advisorCannotResumeAClientConversation() throws Exception {
        when(advisorAgent.chat(anyString(), anyString())).thenReturn("ok");

        mvc.perform(get("/api/chat").param("query", "x").param("conversationId", "web-client-client1-conv1")
                        .with(token("conseiller1", "t", "CONSEILLER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value("conseiller-web-client-client1-conv1"));
        verify(advisorAgent).chat("x", "conseiller-web-client-client1-conv1");
    }
}
