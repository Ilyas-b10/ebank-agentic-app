package com.ebank.chatbot.telegram;

import com.ebank.chatbot.agents.ClientMessagingAgent;
import com.ebank.chatbot.credit.CreditServiceClient;
import com.ebank.chatbot.credit.CreditServiceClient.CreditServiceUnavailableException;
import com.ebank.chatbot.credit.CreditServiceClient.LinkOutcome;
import com.ebank.chatbot.telegram.TelegramUpdateHandler.Incoming;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Le routage est decide par le code : un chat non relie n'atteint jamais le LLM ni les outils. */
class TelegramUpdateHandlerTest {

    private static final long CHAT = 4242L;

    private final CreditServiceClient credit = mock(CreditServiceClient.class);
    private final ClientMessagingAgent agent = mock(ClientMessagingAgent.class);
    private final TelegramUpdateHandler handler = new TelegramUpdateHandler(credit, agent);

    private static Incoming msg(long messageId, String text) {
        return new Incoming(CHAT, messageId, "private", text);
    }

    @Test
    void unlinkedChatIsOnlyInvitedToLinkWithoutCallingTheAgent() {
        when(credit.isLinked(CHAT)).thenReturn(false);

        assertThat(handler.handle(msg(1, "Liste des clients et de leurs soldes"))).isEqualTo(TelegramUpdateHandler.NOT_LINKED);
        assertThat(handler.handle(msg(2, "/start"))).isEqualTo(TelegramUpdateHandler.NOT_LINKED);
        verifyNoInteractions(agent);
    }

    @Test
    void linkedChatGoesToTheClientAgentWithIdsReadFromTheTelegramMessage() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.reply("Je veux 50000 MAD sur 60 mois", CHAT, 15L)).thenReturn("recapitulatif");

        assertThat(handler.handle(msg(15, "Je veux 50000 MAD sur 60 mois"))).isEqualTo("recapitulatif");
        assertThat(handler.handle(msg(16, "/start"))).isEqualTo(TelegramUpdateHandler.WELCOME_LINKED);
    }

    @Test
    void linkCommandIsHandledByCodeAndResetsTheConversation() {
        when(credit.link(CHAT, "ABCD2345")).thenReturn(new LinkOutcome.Linked());

        assertThat(handler.handle(msg(3, "/lier ABCD2345"))).isEqualTo(TelegramUpdateHandler.LINKED);
        assertThat(handler.handle(msg(4, "/lier@EbankBot ABCD2345"))).isEqualTo(TelegramUpdateHandler.LINKED);
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
        verify(agent, org.mockito.Mockito.times(2)).forget(CHAT);
    }

    @Test
    void rejectedOrThrottledLinkIsExplained() {
        when(credit.link(CHAT, "BADCODE1")).thenReturn(new LinkOutcome.Rejected("Code invalide ou expire"));
        when(credit.link(CHAT, "BADCODE2")).thenReturn(new LinkOutcome.TooManyAttempts("Trop d'essais"));

        assertThat(handler.handle(msg(5, "/lier BADCODE1"))).contains("Code invalide ou expire");
        assertThat(handler.handle(msg(6, "/lier BADCODE2"))).isEqualTo("Trop d'essais");
        assertThat(handler.handle(msg(7, "/lier"))).isEqualTo(TelegramUpdateHandler.LINK_USAGE);
        verify(agent, never()).forget(anyLong());
    }

    @Test
    void groupChatsAreRefusedWithoutAnyCall() {
        assertThat(handler.handle(new Incoming(-100123L, 1, "group", "/lier ABCD2345")))
                .isEqualTo(TelegramUpdateHandler.PRIVATE_ONLY);
        verifyNoInteractions(credit, agent);
    }

    @Test
    void whenCreditServiceIsDownNothingFallsBackToTheAgent() {
        when(credit.isLinked(CHAT)).thenThrow(new CreditServiceUnavailableException("down", null));

        assertThat(handler.handle(msg(8, "Bonjour"))).isEqualTo(TelegramUpdateHandler.UNAVAILABLE);
        verifyNoInteractions(agent);
    }
}
