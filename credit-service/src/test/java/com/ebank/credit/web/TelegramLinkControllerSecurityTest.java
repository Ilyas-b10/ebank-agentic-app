package com.ebank.credit.web;

import com.ebank.credit.security.CurrentClientResolver;
import com.ebank.credit.telegram.CreditDraft;
import com.ebank.credit.telegram.CreditDraftService;
import com.ebank.credit.telegram.TelegramLink;
import com.ebank.credit.telegram.TelegramLinkService;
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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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

/**
 * Liaison Telegram : le client (JWT) gere son code ; seul le chatbot (SERVICE + azp ebank-chatbot) lie un chat,
 * consulte l'etat d'un chat et atteint le serveur MCP.
 */
@WebMvcTest(value = TelegramLinkController.class, properties = "spring.cloud.config.enabled=false")
@Import(SecurityTestConfig.class)
class TelegramLinkControllerSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TelegramLinkService service;

    @MockitoBean
    CurrentClientResolver resolver;

    @MockitoBean
    CreditDraftService drafts;

    @MockitoBean
    JwtDecoder jwtDecoder;

    private static RequestPostProcessor token(String username, String role, String azp) {
        return jwt().jwt(j -> j.claim("preferred_username", username).claim("azp", azp)
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(KeycloakJwt::realmRoles);
    }

    private static RequestPostProcessor client1() {
        return token("client1", "CLIENT", "ebank-angular");
    }

    private static RequestPostProcessor chatbot() {
        return token("service-account-ebank-chatbot", "SERVICE", "ebank-chatbot");
    }

    /** Role SERVICE mais autre client Keycloak : refuse. */
    private static RequestPostProcessor ebankService() {
        return token("service-account-ebank-service", "SERVICE", "ebank-service");
    }

    @Test
    void clientGetsACodeForTheClientResolvedFromItsToken() throws Exception {
        when(resolver.clientId(any())).thenReturn(1L);
        when(service.generateCode(1L)).thenReturn(
                new TelegramLinkService.GeneratedCode("ABCD2345", Instant.parse("2026-03-10T09:10:00Z"), Duration.ofMinutes(10)));

        mvc.perform(post("/api/telegram/link-code").with(client1()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("ABCD2345"))
                .andExpect(jsonPath("$.ttlSeconds").value(600));
    }

    @Test
    void onlyClientsManageTheirLink() throws Exception {
        for (var other : List.of(token("conseiller1", "CONSEILLER", "ebank-angular"), chatbot(), ebankService())) {
            mvc.perform(post("/api/telegram/link-code").with(other)).andExpect(status().isForbidden());
            mvc.perform(get("/api/telegram/link").with(other)).andExpect(status().isForbidden());
            mvc.perform(delete("/api/telegram/link").with(other)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/telegram/link-code")).andExpect(status().isUnauthorized());
        verify(service, never()).generateCode(anyLong());
    }

    @Test
    void clientSeesAndRemovesItsOwnLink() throws Exception {
        when(resolver.clientId(any())).thenReturn(1L);
        when(service.linkOfClient(1L)).thenReturn(Optional.of(new TelegramLink(42L, 1L, Instant.parse("2026-03-10T09:00:00Z"))));

        mvc.perform(get("/api/telegram/link").with(client1()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(true))
                .andExpect(jsonPath("$.chatId").doesNotExist());
        mvc.perform(delete("/api/telegram/link").with(client1())).andExpect(status().isNoContent());
        verify(service).unlink(1L);
    }

    @Test
    void onlyTheChatbotLinksAChat() throws Exception {
        when(service.link(eq(42L), eq("ABCD2345"))).thenReturn(new TelegramLink(42L, 1L, Instant.now()));
        String body = "{\"chatId\":42,\"code\":\"ABCD2345\"}";

        for (var other : List.of(client1(), ebankService(), token("conseiller1", "CONSEILLER", "ebank-angular"))) {
            mvc.perform(post("/api/telegram/links").with(other).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/telegram/links/42").with(other)).andExpect(status().isForbidden());
        }
        verify(service, never()).link(any(), any());

        mvc.perform(post("/api/telegram/links").with(chatbot()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(true));
        when(service.clientIdOfChat(42L)).thenReturn(Optional.of(1L));
        mvc.perform(get("/api/telegram/links/42").with(chatbot()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(true))
                .andExpect(jsonPath("$.clientId").doesNotExist());
    }

    @Test
    void onlyTheChatbotReadsAPendingDraft() throws Exception {
        when(drafts.pending(42L)).thenReturn(Optional.of(new CreditDraft(42L, 1L, new java.math.BigDecimal("80000.00"), 60, 10L,
                Instant.parse("2026-03-10T09:00:00Z"), Instant.parse("2026-03-10T09:15:00Z"))));

        for (var other : List.of(client1(), ebankService(), token("conseiller1", "CONSEILLER", "ebank-angular"))) {
            mvc.perform(get("/api/telegram/drafts/42").with(other)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/telegram/drafts/42").with(chatbot()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(true))
                .andExpect(jsonPath("$.amount").value(80000.00))
                .andExpect(jsonPath("$.durationMonths").value(60))
                .andExpect(jsonPath("$.sourceMessageId").value(10))
                .andExpect(jsonPath("$.clientId").doesNotExist());
        mvc.perform(get("/api/telegram/drafts/43").with(chatbot()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(false));
    }

    /** /sse et /mcp/** : 403 pour tout autre que le chatbot ; le chatbot passe la securite (404 ici : pas de serveur MCP dans ce test). */
    @Test
    void mcpEndpointsAreReservedToTheChatbot() throws Exception {
        for (var other : List.of(client1(), ebankService(), token("conseiller1", "CONSEILLER", "ebank-angular"))) {
            mvc.perform(get("/sse").with(other)).andExpect(status().isForbidden());
            mvc.perform(post("/mcp/message").with(other)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/sse")).andExpect(status().isUnauthorized());
        mvc.perform(get("/sse").with(chatbot())).andExpect(status().isNotFound());
    }
}
