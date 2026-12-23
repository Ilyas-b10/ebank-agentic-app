package com.ebank.credit.web;

import com.ebank.credit.simulation.CreditSimulationDto;
import com.ebank.credit.simulation.CreditSimulator;
import com.ebank.security.KeycloakJwt;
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
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = CreditSimulationController.class, properties = "spring.cloud.config.enabled=false")
@Import(SecurityTestConfig.class)
class CreditSimulationControllerSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CreditSimulator simulator;

    @MockitoBean
    JwtDecoder jwtDecoder;

    private static RequestPostProcessor token(String username, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", username)
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(KeycloakJwt::realmRoles);
    }

    @Test
    void clientAndAdvisorCanSimulate() throws Exception {
        when(simulator.simulate(any(), eq(60))).thenReturn(new CreditSimulationDto(new BigDecimal("100000.00"), 60,
                new BigDecimal("5.5"), new BigDecimal("1910.12"), new BigDecimal("114607.20"), new BigDecimal("14607.20")));

        mvc.perform(get("/api/credits/simulation").param("amount", "100000").param("durationMonths", "60")
                        .with(token("client1", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyPayment").value(1910.12))
                .andExpect(jsonPath("$.totalCost").value(14607.20));
        mvc.perform(get("/api/credits/simulation").param("amount", "100000").param("durationMonths", "60")
                .with(token("conseiller1", "CONSEILLER"))).andExpect(status().isOk());
    }

    @Test
    void anonymousAndServiceAccountsCannotSimulate() throws Exception {
        mvc.perform(get("/api/credits/simulation").param("amount", "1000").param("durationMonths", "12"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/credits/simulation").param("amount", "1000").param("durationMonths", "12")
                .with(token("ebank-service", "SERVICE"))).andExpect(status().isForbidden());
    }

    @Test
    void outOfRulesIs400WithTheMessage() throws Exception {
        when(simulator.simulate(any(), eq(400)))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "La durée doit être comprise entre 6 et 360 mois"));

        mvc.perform(get("/api/credits/simulation").param("amount", "1000").param("durationMonths", "400")
                        .with(token("client1", "CLIENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("La durée doit être comprise entre 6 et 360 mois"));
        mvc.perform(get("/api/credits/simulation").param("amount", "abc").param("durationMonths", "12")
                .with(token("client1", "CLIENT"))).andExpect(status().isBadRequest());
    }
}
