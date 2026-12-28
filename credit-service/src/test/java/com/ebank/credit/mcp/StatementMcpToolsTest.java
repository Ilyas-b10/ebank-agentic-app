package com.ebank.credit.mcp;

import com.ebank.credit.security.WebIdentityResolver;
import com.ebank.credit.statements.StatementServiceClient;
import com.ebank.credit.statements.StatementServiceClient.Statement;
import com.ebank.credit.statements.StatementTextService;
import com.ebank.credit.telegram.TelegramLinkService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Releves par MCP : client du chat relie ou du jeton web, jamais un autre. */
class StatementMcpToolsTest {

    final StatementServiceClient client = mock(StatementServiceClient.class);
    final TelegramLinkService links = mock(TelegramLinkService.class);
    final WebIdentityResolver web = mock(WebIdentityResolver.class);
    final StatementMcpTools tools = new StatementMcpTools(new StatementTextService(client), links, web);

    static Statement statement(String month) {
        return new Statement(1L, "ab12-cd34", "CURRENT_ACCOUNT", "MAD", month, new BigDecimal("1000.00"),
                new BigDecimal("1399.90"), new BigDecimal("100.10"), new BigDecimal("500.00"), 2);
    }

    @Test
    void linkedChatGetsTheStatementsOfItsClientAsAFixedText() {
        when(links.clientIdOfChat(42L)).thenReturn(Optional.of(1L));
        when(client.ofCustomer(1L)).thenReturn(List.of(statement("2026-02"), statement("2026-01")));

        assertThat(tools.consulterMesReleves(42L, 1L, null, null))
                .startsWith("Vos relevés mensuels (2) :")
                .contains("Janvier 2026, compte courant ····cd34", "Solde d'ouverture : 1 000,00 MAD",
                        "Débits : 100,10 MAD", "Solde de clôture : 1 399,90 MAD");
        assertThat(tools.consulterMesReleves(42L, 1L, null, "2026-01")).startsWith("Votre relevé mensuel :")
                .doesNotContain("Février");
        assertThat(tools.consulterMesReleves(42L, 1L, null, "2025-01")).isEqualTo("Vous n'avez aucun relevé pour janvier 2025.");
        assertThat(tools.consulterMesReleves(42L, 1L, null, "janvier")).startsWith("REFUS : Mois invalide");
    }

    @Test
    void webIdentityComesFromTheToken() {
        when(web.clientId("jeton")).thenReturn(2L);
        when(client.ofCustomer(2L)).thenReturn(List.of());
        assertThat(tools.consulterMesReleves(null, 1L, "jeton", null)).isEqualTo("Vous n'avez encore aucun relevé mensuel.");
    }

    @Test
    void unlinkedMissingOrAmbiguousIdentityIsRefusedWithoutReadingAnything() {
        when(links.clientIdOfChat(43L)).thenReturn(Optional.empty());
        assertThat(tools.consulterMesReleves(43L, 1L, null, null)).startsWith("REFUS : Compte Telegram non relié");
        assertThat(tools.consulterMesReleves(null, 1L, null, null)).startsWith("REFUS");
        assertThat(tools.consulterMesReleves(43L, 1L, "jeton", null)).startsWith("REFUS : Identité ambiguë");
        verifyNoInteractions(client);
    }

    @Test
    void unavailableServiceIsARefusalNotAnException() {
        when(links.clientIdOfChat(42L)).thenReturn(Optional.of(1L));
        when(client.ofCustomer(1L)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "indisponible"));
        assertThat(tools.consulterMesReleves(42L, 1L, null, null)).isEqualTo("REFUS : indisponible");
    }
}
