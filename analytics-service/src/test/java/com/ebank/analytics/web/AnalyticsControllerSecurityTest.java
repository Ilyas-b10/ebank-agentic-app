package com.ebank.analytics.web;

import com.ebank.analytics.config.AnalyticsProperties;
import com.ebank.analytics.query.AnalyticsQueryService;
import com.ebank.analytics.query.AnalyticsUnavailableException;
import com.ebank.analytics.security.SecurityConfig;
import com.ebank.analytics.streams.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Indicateurs reserves au conseiller : 401 sans jeton, 403 pour un client ou un compte de service. */
@WebMvcTest(AnalyticsController.class)
@Import({SecurityConfig.class, LiveOperationsHub.class})
class AnalyticsControllerSecurityTest {

    @Autowired
    MockMvc mvc;
    @MockitoBean
    AnalyticsQueryService queries;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @TestConfiguration
    static class Props {
        @Bean
        AnalyticsProperties analyticsProperties() {
            return TestEvents.PROPS;
        }
    }

    private static RequestPostProcessor as(String user, String role) {
        return jwt().jwt(j -> j.claim("preferred_username", user)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(get("/api/analytics/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/analytics/stream")).andExpect(status().isUnauthorized());
    }

    @Test
    void clientAndServiceAccountsGet403() throws Exception {
        for (RequestPostProcessor other : new RequestPostProcessor[]{as("client1", "CLIENT"), as("service-account-ebank-service", "SERVICE")}) {
            mvc.perform(get("/api/analytics/summary").with(other)).andExpect(status().isForbidden());
            mvc.perform(get("/api/analytics/accounts/A1").with(other)).andExpect(status().isForbidden());
            mvc.perform(get("/api/analytics/stream").with(other)).andExpect(status().isForbidden());
        }
    }

    @Test
    void advisorReadsIndicatorsAndOpensTheStream() throws Exception {
        mvc.perform(get("/api/analytics/summary").with(as("conseiller1", "CONSEILLER"))).andExpect(status().isOk());
        mvc.perform(get("/api/analytics/stream").with(as("conseiller1", "CONSEILLER")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/event-stream"));
    }

    @Test
    void unavailableStreamGives503AndBadPeriod400() throws Exception {
        when(queries.summary(any(), any())).thenThrow(new AnalyticsUnavailableException("Flux pas pret"));
        mvc.perform(get("/api/analytics/summary").with(as("conseiller1", "CONSEILLER")))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/analytics/summary?from=pas-une-date").with(as("conseiller1", "CONSEILLER")))
                .andExpect(status().isBadRequest());
    }
}
