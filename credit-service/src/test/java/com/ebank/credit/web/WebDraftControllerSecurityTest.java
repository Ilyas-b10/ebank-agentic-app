package com.ebank.credit.web;

import com.ebank.credit.assistant.WebCreditDraft;
import com.ebank.credit.assistant.WebCreditDraftService;
import com.ebank.credit.assistant.WebDraftController;
import com.ebank.credit.security.CurrentClientResolver;
import com.ebank.security.KeycloakJwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Brouillon web : celui du client du jeton uniquement. */
@WebMvcTest(value = WebDraftController.class, properties = "spring.cloud.config.enabled=false")
@Import(SecurityTestConfig.class)
class WebDraftControllerSecurityTest {

    @Autowired MockMvc mvc;
    @MockitoBean WebCreditDraftService drafts;
    @MockitoBean CurrentClientResolver resolver;
    @MockitoBean JwtDecoder jwtDecoder;

    static RequestPostProcessor token(String username, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", username)
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(KeycloakJwt::realmRoles);
    }

    @Test
    void pendingDraftOfTheTokenOwner() throws Exception {
        when(resolver.clientId(any())).thenReturn(1L);
        when(drafts.pending(1L)).thenReturn(Optional.of(new WebCreditDraft(1L, new BigDecimal("75000.00"), 48, 100L,
                Instant.parse("2026-03-10T09:00:00Z"), Instant.parse("2026-03-10T09:15:00Z"))));

        mvc.perform(get("/api/credits/drafts/me").param("clientId", "2").with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(true))
                .andExpect(jsonPath("$.amount").value(75000.00))
                .andExpect(jsonPath("$.sourceMessageId").value(100));
    }

    @Test
    void noDraftAndRoles() throws Exception {
        when(resolver.clientId(any())).thenReturn(1L);
        when(drafts.pending(1L)).thenReturn(Optional.empty());

        mvc.perform(get("/api/credits/drafts/me").with(token("client1", "CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pending").value(false));
        mvc.perform(get("/api/credits/drafts/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/credits/drafts/me").with(token("conseiller1", "CONSEILLER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/credits/drafts/me").with(token("ebank-chatbot", "SERVICE"))).andExpect(status().isForbidden());
    }
}
