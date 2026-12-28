package com.ebank.statement;

import com.ebank.security.KeycloakJwt;
import com.ebank.statement.batch.StatementRunService;
import com.ebank.statement.batch.StatementRunService.Run;
import com.ebank.statement.clients.CustomerClient.LinkedCustomer;
import com.ebank.statement.pdf.StatementPdf;
import com.ebank.statement.security.CurrentCustomerResolver;
import com.ebank.statement.security.SecurityConfig;
import com.ebank.statement.service.StatementDtos.Detail;
import com.ebank.statement.service.StatementDtos.Summary;
import com.ebank.statement.service.StatementQueryService;
import com.ebank.statement.web.StatementController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Droits : le client ne voit que ses releves, seul le conseiller lance le job, seul credit-service lit par client. */
@WebMvcTest(value = StatementController.class, properties = "spring.cloud.config.enabled=false")
@Import({SecurityConfig.class, StatementPdf.class})
class StatementControllerSecurityTest {

    @Autowired MockMvc mvc;
    @MockitoBean StatementQueryService statements;
    @MockitoBean StatementRunService runs;
    @MockitoBean CurrentCustomerResolver resolver;
    @MockitoBean JwtDecoder jwtDecoder;

    static final Summary SUMMARY = new Summary(7L, "ab12-cd34", "CURRENT_ACCOUNT", "MAD", "2026-01", BigDecimal.TEN,
            BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE, 2, Instant.EPOCH);

    static RequestPostProcessor token(String username, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", username).claim("azp", username)
                .claim("realm_access", Map.of("roles", List.of(role)))).authorities(KeycloakJwt::realmRoles);
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/statements/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/statements/runs").param("month", "2026-01")).andExpect(status().isUnauthorized());
    }

    @Test
    void clientReadsAndDownloadsOnlyItsOwnStatements() throws Exception {
        when(resolver.customer(any())).thenReturn(new LinkedCustomer(1L, "Mohamed"));
        when(statements.ofCustomer(1L)).thenReturn(List.of(SUMMARY));
        when(statements.detail(7L, 1L)).thenReturn(new Detail(SUMMARY, List.of()));
        when(statements.detail(8L, 1L)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "introuvable"));

        mvc.perform(get("/api/statements/me").param("customerId", "2").with(token("client1", "CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(7));
        mvc.perform(get("/api/statements/me/7/pdf").with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("releve-courant-cd34-2026-01.pdf")));
        mvc.perform(get("/api/statements/me/8").with(token("client1", "CLIENT"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/statements/me/8/pdf").with(token("client1", "CLIENT"))).andExpect(status().isNotFound());
        verify(statements, never()).ofCustomer(2L);
    }

    @Test
    void clientCannotLaunchTheJobAndAdvisorCannotReadTheClientSpace() throws Exception {
        mvc.perform(post("/api/statements/runs").param("month", "2026-01").with(token("client1", "CLIENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/statements/runs").with(token("client1", "CLIENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/statements/me").with(token("conseiller1", "CONSEILLER"))).andExpect(status().isForbidden());
        verify(runs, never()).run(any(), any());
    }

    @Test
    void advisorLaunchesTheJobForAMonth() throws Exception {
        when(runs.run(YearMonth.of(2026, 1), "CONSEILLER"))
                .thenReturn(new Run(1L, "2026-01", "COMPLETED", "CONSEILLER", 2, 2, 0, null, null));
        mvc.perform(post("/api/statements/runs").param("month", "2026-01").with(token("conseiller1", "CONSEILLER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(2));
        mvc.perform(post("/api/statements/runs").param("month", "janvier").with(token("conseiller1", "CONSEILLER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyCreditServiceReadsStatementsByCustomer() throws Exception {
        mvc.perform(get("/api/statements/customers/1").with(token("credit-service", "SERVICE"))).andExpect(status().isOk());
        mvc.perform(get("/api/statements/customers/1").with(token("ebank-chatbot", "SERVICE"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/statements/customers/1").with(token("client1", "CLIENT"))).andExpect(status().isForbidden());
    }
}
