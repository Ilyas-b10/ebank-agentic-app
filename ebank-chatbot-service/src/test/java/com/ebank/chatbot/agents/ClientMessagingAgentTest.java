package com.ebank.chatbot.agents;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClientMessagingAgentTest {

    @Test
    void toolTextUnwrapsTheMcpContentList() {
        String raw = "[{\"type\":\"text\",\"text\":\"\\\"DEMANDE ENREGISTREE : reference CR-2026-0010\\\"\"}]";

        assertThat(ClientMessagingAgent.toolText(raw)).isEqualTo("DEMANDE ENREGISTREE : reference CR-2026-0010");
        assertThat(ClientMessagingAgent.toolText("REFUS : service indisponible")).isEqualTo("REFUS : service indisponible");
    }

    @Test
    void promptAsksForTheOutOfScopeMarkerAndNoRecap() {
        assertThat(ClientMessagingAgent.SYSTEM_PROMPT).contains(ClientMessagingAgent.OUT_OF_SCOPE_MARKER)
                .contains("n'ecris pas de recapitulatif");
    }
}
