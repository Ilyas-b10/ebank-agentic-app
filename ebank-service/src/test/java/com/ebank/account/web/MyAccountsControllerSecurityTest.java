package com.ebank.account.web;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.dto.BankAccountDto;
import com.ebank.account.dto.ClientAccountDtos.MyAccountsDto;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferRequest;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferResult;
import com.ebank.account.enums.AccountType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import com.ebank.account.security.CurrentCustomerResolver;
import com.ebank.account.security.SecurityConfig;
import com.ebank.account.services.BankAccountService;
import com.ebank.account.services.ClientAccountService;
import com.ebank.account.services.StatementService;
import com.ebank.security.KeycloakJwt;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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

/** /api/accounts/me : role CLIENT, identite resolue a partir du jeton, compte d'un autre client = 404. */
@WebMvcTest(value = {MyAccountsController.class, BankAccountRestController.class},
        properties = "spring.cloud.config.enabled=false")
@Import(SecurityConfig.class)
class MyAccountsControllerSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean ClientAccountService service;
    @MockitoBean CurrentCustomerResolver resolver;
    @MockitoBean StatementService statements;
    @MockitoBean BankAccountService bankAccountService;
    @MockitoBean CustomerRestClient customerRestClient;
    @MockitoBean JwtDecoder jwtDecoder;
    // CommandLineRunner de demo de EbankServiceApplication
    @MockitoBean BankAccountRepository bankAccountRepository;
    @MockitoBean AccountOperationRepository accountOperationRepository;
    @MockitoBean ClientRegistrationRepository registrations;
    @MockitoBean OAuth2AuthorizedClientService clientService;

    static RequestPostProcessor token(String username, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", username)
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(KeycloakJwt::realmRoles);
    }

    static BankAccountDto dto(String id, long customerId) {
        return new BankAccountDto(id, null, 100, "MAD", AccountType.CURRENT_ACCOUNT, customerId);
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/accounts/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/accounts/me/C1")).andExpect(status().isUnauthorized());
    }

    @Test
    void advisorAndServiceCannotUseTheClientSpace() throws Exception {
        mvc.perform(get("/api/accounts/me").with(token("conseiller1", "CONSEILLER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/accounts/me/C1").with(token("ebank-chatbot", "SERVICE"))).andExpect(status().isForbidden());
        verify(resolver, never()).customerId(any());
    }

    @Test
    void clientStillCannotReachTheAdvisorEndpoints() throws Exception {
        mvc.perform(get("/api/accounts").with(token("client1", "CLIENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/accounts/C1").with(token("client1", "CLIENT"))).andExpect(status().isForbidden());
    }

    @Test
    void myAccountsAreThoseOfTheTokenOwnerAndQueryParametersAreIgnored() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(service.myAccounts(1L)).thenReturn(new MyAccountsDto(100, "MAD", 1, List.of(dto("C1", 1L))));

        mvc.perform(get("/api/accounts/me").param("customerId", "2").with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBalance").value(100))
                .andExpect(jsonPath("$.accounts[0].customerId").value(1));
        verify(service).myAccounts(1L);
    }

    @Test
    void historyOfMyAccountWithTypeFilter() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(service.myAccount(eq(1L), eq("C1"), any())).thenReturn(dto("C1", 1L));

        mvc.perform(get("/api/accounts/me/C1").param("type", "CREDIT").with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("C1"));
        verify(service).myAccount(1L, "C1", com.ebank.account.enums.OperationType.CREDIT);
    }

    @Test
    void anotherClientsAccountIs404() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(service.myAccount(eq(1L), eq("X9"), isNull()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte X9 introuvable"));

        mvc.perform(get("/api/accounts/me/X9").with(token("client1", "CLIENT"))).andExpect(status().isNotFound());
    }

    @Test
    void invalidTypeIs400() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        mvc.perform(get("/api/accounts/me/C1").param("type", "VIREMENT").with(token("client1", "CLIENT")))
                .andExpect(status().isBadRequest());
    }
    // ------------------------------------------------------------------ virement

    @Test
    void transferIsForTheTokenOwnerOnlyAndBodyClientIdIsIgnored() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(service.transfer(eq(1L), any())).thenReturn(new OwnTransferResult("SUCCESS", "C1", "S1", 10, "MAD", 90, 110));

        mvc.perform(post("/api/accounts/me/transfer").with(token("client1", "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":\"C1\",\"destinationAccountId\":\"S1\",\"amount\":10,\"customerId\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.sourceBalance").value(90));
        ArgumentCaptor<OwnTransferRequest> body = ArgumentCaptor.forClass(OwnTransferRequest.class);
        verify(service).transfer(eq(1L), body.capture());
        org.assertj.core.api.Assertions.assertThat(body.getValue().amount()).isEqualByComparingTo("10");
    }

    @Test
    void transferRequiresTheClientRole() throws Exception {
        mvc.perform(post("/api/accounts/me/transfer").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/accounts/me/transfer").with(token("conseiller1", "CONSEILLER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verify(service, never()).transfer(any(), any());
    }

    @Test
    void transferToAnotherClientsAccountIs404AndInsufficientBalanceIs400() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(service.transfer(eq(1L), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte X9 introuvable"))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Solde insuffisant"));
        String body = "{\"sourceAccountId\":\"C1\",\"destinationAccountId\":\"X9\",\"amount\":10}";

        mvc.perform(post("/api/accounts/me/transfer").with(token("client1", "CLIENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(post("/api/accounts/me/transfer").with(token("client1", "CLIENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }
    // ------------------------------------------------------------------ releve CSV

    @Test
    void statementIsACsvAttachmentForTheTokenOwner() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(statements.statement(1L, "C1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 31)))
                .thenReturn(new StatementService.Statement("releve-courant-00C1-du-2026-01-01-au-2026-01-31.csv",
                        "Date;Type\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8), 0));

        mvc.perform(get("/api/accounts/me/C1/statement").param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("attachment; filename=\"releve-courant-00C1-du-2026-01-01-au-2026-01-31.csv\"")))
                .andExpect(header().string("X-Operation-Count", "0"))
                .andExpect(content().string("Date;Type\r\n"));
    }

    @Test
    void statementOfAnotherClientsAccountIs404AndBadDatesAre400() throws Exception {
        when(resolver.customerId(any())).thenReturn(1L);
        when(statements.statement(eq(1L), eq("X9"), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte X9 introuvable"));

        mvc.perform(get("/api/accounts/me/X9/statement").with(token("client1", "CLIENT"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/accounts/me/C1/statement").param("from", "31/01/2026").with(token("client1", "CLIENT")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/accounts/me/C1/statement").with(token("conseiller1", "CONSEILLER")))
                .andExpect(status().isForbidden());
    }
}
