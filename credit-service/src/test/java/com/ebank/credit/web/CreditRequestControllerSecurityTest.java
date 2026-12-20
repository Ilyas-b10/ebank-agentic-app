package com.ebank.credit.web;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.security.CurrentClientResolver;
import com.ebank.credit.security.SecurityConfig;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.services.CreditRules;
import com.ebank.security.KeycloakJwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Droits cote serveur : identite uniquement via JWT, roles appliques par @PreAuthorize. */
@WebMvcTest(value = CreditRequestController.class, properties = "spring.cloud.config.enabled=false")
@Import({SecurityConfig.class, ApiExceptionHandler.class})
class CreditRequestControllerSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CreditRequestService service;

    @MockitoBean
    CurrentClientResolver resolver;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    CreditRules rules;

    /** Jeton simule, converti exactement comme en production (roles de realm Keycloak). */
    private static RequestPostProcessor token(String username, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", username)
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(KeycloakJwt::realmRoles);
    }

    private static CreditRequest request(Long clientId) {
        return new CreditRequest("CR-2026-0001", clientId, new BigDecimal("1000.00"), 12, Channel.ANGULAR, Instant.now());
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/credits/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/credits/stats")).andExpect(status().isUnauthorized());
    }

    @Test
    void legacyDebugHeadersAreIgnored() throws Exception {
        mvc.perform(get("/api/credits").header("X-Debug-Role", "CONSEILLER"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/credits").header("X-Debug-Role", "CLIENT").header("X-Debug-Client-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1000,\"durationMonths\":12}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void clientCannotListAllDecideOrReadStats() throws Exception {
        var client = token("client1", "CLIENT");
        mvc.perform(get("/api/credits").with(client)).andExpect(status().isForbidden());
        mvc.perform(get("/api/credits/stats").with(client)).andExpect(status().isForbidden());
        mvc.perform(put("/api/credits/1/decision").with(client).contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"ACCEPTER\"}")).andExpect(status().isForbidden());
        verify(service, never()).decide(any(), any(), any());
    }

    @Test
    void advisorCannotSubmitOrUseClientSpace() throws Exception {
        var advisor = token("conseiller1", "CONSEILLER");
        mvc.perform(get("/api/credits/me").with(advisor)).andExpect(status().isForbidden());
        mvc.perform(post("/api/credits").with(advisor).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1000,\"durationMonths\":12}")).andExpect(status().isForbidden());
    }

    @Test
    void submitUsesClientResolvedFromTokenAndIgnoresBodyClientId() throws Exception {
        when(resolver.clientId(any())).thenReturn(1L);
        when(service.submit(eq(1L), any(), eq(12), eq(Channel.ANGULAR))).thenReturn(request(1L));

        mvc.perform(post("/api/credits").with(token("client1", "CLIENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000,\"durationMonths\":12,\"clientId\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference").value("CR-2026-0001"))
                .andExpect(jsonPath("$.clientId").value(1));
        verify(service).submit(eq(1L), eq(new BigDecimal("1000")), eq(12), eq(Channel.ANGULAR));
    }

    @Test
    void myRequestsAreThoseOfTheTokenOwner() throws Exception {
        when(resolver.clientId(any())).thenReturn(2L);
        when(service.findByClient(2L)).thenReturn(List.of(request(2L)));

        mvc.perform(get("/api/credits/me").with(token("client2", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].clientId").value(2));
        verify(service).findByClient(2L);
    }

    @Test
    void anotherClientsRequestIs403ButAdvisorSeesIt() throws Exception {
        when(resolver.clientId(any())).thenReturn(2L);
        when(service.getForClient(5L, 2L))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette demande ne vous appartient pas"));
        when(service.get(5L)).thenReturn(request(1L));

        mvc.perform(get("/api/credits/5").with(token("client2", "CLIENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/credits/5").with(token("conseiller1", "CONSEILLER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(1));
    }

    @Test
    void serviceAccountHasNoAccessToCredits() throws Exception {
        mvc.perform(get("/api/credits").with(token("service-account-ebank-chatbot", "SERVICE")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/credits/rules").with(token("service-account-ebank-chatbot", "SERVICE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rulesAreReadableByClientAndAdvisorOnly() throws Exception {
        when(rules.amount()).thenReturn(new CreditRules.Amount(new BigDecimal("5000000")));
        when(rules.duration()).thenReturn(new CreditRules.Duration(6, 360));
        mvc.perform(get("/api/credits/rules")).andExpect(status().isUnauthorized());
        for (var t : List.of(token("client1", "CLIENT"), token("conseiller1", "CONSEILLER"))) {
            mvc.perform(get("/api/credits/rules").with(t))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.amountMax").value(5000000))
                    .andExpect(jsonPath("$.durationMin").value(6))
                    .andExpect(jsonPath("$.durationMax").value(360));
        }
    }
}
