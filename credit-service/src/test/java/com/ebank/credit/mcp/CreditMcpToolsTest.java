package com.ebank.credit.mcp;

import com.ebank.credit.telegram.CreditDraftService;
import com.ebank.credit.telegram.CreditStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CreditMcpToolsTest {

    private final CreditStatusService status = mock(CreditStatusService.class);
    private final CreditMcpTools tools = new CreditMcpTools(mock(CreditDraftService.class), status);

    @Test
    void statusToolReturnsTheFixedTextOfTheLinkedClient() {
        when(status.statusText(42L)).thenReturn("Votre demande de crédit :\n\nCR-2026-0010 — ...");

        assertThat(tools.consulterMesDemandes(42L, 7L)).startsWith("Votre demande de crédit :");
    }

    @Test
    void unlinkedChatIsRefused() {
        when(status.statusText(43L)).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte Telegram non relie"));

        assertThat(tools.consulterMesDemandes(43L, 7L)).isEqualTo("REFUS : Compte Telegram non relie");
    }
}
