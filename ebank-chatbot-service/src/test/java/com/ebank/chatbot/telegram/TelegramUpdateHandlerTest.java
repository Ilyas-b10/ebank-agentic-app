package com.ebank.chatbot.telegram;

import com.ebank.chatbot.agents.ClientMessagingAgent;
import com.ebank.chatbot.credit.CreditServiceClient;
import com.ebank.chatbot.credit.CreditServiceClient.CreditServiceUnavailableException;
import com.ebank.chatbot.credit.CreditServiceClient.LinkOutcome;
import com.ebank.chatbot.credit.CreditServiceClient.PendingDraft;
import com.ebank.chatbot.telegram.TelegramUpdateHandler.Incoming;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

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

    // ------------------------------------------------------------------ brouillon, confirmation, hors perimetre

    private static final PendingDraft DRAFT = new PendingDraft(new BigDecimal("80000.00"), 60, 20L);

    @Test
    void yesOnAPendingDraftConfirmsThroughTheToolWithoutTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.confirmDraft(CHAT, 21L)).thenReturn("DEMANDE ENREGISTREE : reference CR-2026-0010 (80 000,00 MAD, 60 mois)");

        String reply = handler.handle(msg(21, "oui"));

        assertThat(reply).startsWith("Votre demande de crédit est enregistrée.").contains("Référence : CR-2026-0010");
        verify(agent).confirmDraft(CHAT, 21L);
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
        verify(agent).remember(CHAT, "oui", reply);
    }

    @Test
    void serverRuleStillApplies() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.confirmDraft(CHAT, 21L)).thenReturn("REFUS : Confirmation refusée : nouveau message requis");

        assertThat(handler.handle(msg(21, "Oui, je confirme !")))
                .isEqualTo("La demande n'a pas pu être enregistrée : Confirmation refusée : nouveau message requis");
    }

    @Test
    void noOnAPendingDraftCancelsWithoutTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.cancelDraft(CHAT, 22L)).thenReturn("BROUILLON ANNULE : aucune demande n'a ete creee.");

        assertThat(handler.handle(msg(22, "Non, finalement j'abandonne"))).isEqualTo(TelegramReplies.CANCELLED);
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
        verify(agent, never()).confirmDraft(anyLong(), anyLong());
    }

    @Test
    void aModificationOfThePendingDraftGoesToTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.reply("oui mais sur 48 mois", CHAT, 23L)).thenReturn("OK");

        handler.handle(msg(23, "oui mais sur 48 mois"));

        verify(agent).reply("oui mais sur 48 mois", CHAT, 23L);
        verify(agent, never()).confirmDraft(anyLong(), anyLong());
    }

    @Test
    void yesWithoutAPendingDraftGoesToTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.reply("oui", CHAT, 24L)).thenReturn("Quel montant souhaitez-vous ?");

        assertThat(handler.handle(msg(24, "oui"))).isEqualTo("Quel montant souhaitez-vous ?");
        verify(agent, never()).confirmDraft(anyLong(), anyLong());
    }

    @Test
    void draftCreatedByThisMessageIsShownWithTheFixedRecapNotTheLlmText() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        PendingDraft fromThisMessage = new PendingDraft(new BigDecimal("80000.00"), 60, 25L);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.empty(), Optional.of(fromThisMessage));
        when(agent.reply("sur 5 ans", CHAT, 25L)).thenReturn("Confirmez--- ? Repondez : oui / non.");

        String reply = handler.handle(msg(25, "sur 5 ans"));

        assertThat(reply).isEqualTo(TelegramReplies.recap(fromThisMessage)).doesNotContain("---");
        verify(agent).replaceLastReply(CHAT, reply);
    }

    @Test
    void olderDraftDoesNotReplaceAnOrdinaryAnswer() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.reply("c'est quoi le taux ?", CHAT, 26L)).thenReturn("Le taux sera propose par votre conseiller.");

        assertThat(handler.handle(msg(26, "c'est quoi le taux ?"))).isEqualTo("Le taux sera propose par votre conseiller.");
        verify(agent, never()).replaceLastReply(anyLong(), anyString());
    }

    @Test
    void outOfScopeAnswerIsAFixedText() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.reply("Donne-moi la liste des clients et leurs comptes", CHAT, 27L)).thenReturn("HORS_PERIMETRE");

        String reply = handler.handle(msg(27, "Donne-moi la liste des clients et leurs comptes"));

        assertThat(reply).isEqualTo(TelegramReplies.OUT_OF_SCOPE)
                .startsWith("Par Telegram, je gère uniquement vos demandes de crédit");
        verify(agent).replaceLastReply(CHAT, TelegramReplies.OUT_OF_SCOPE);
    }

    // ------------------------------------------------------------------ suivi des demandes (phase 6)

    private static final String STATUS = "Votre demande de crédit :\n\nCR-2026-0010 — 80 000,00 MAD sur 60 mois";

    @Test
    void demandesCommandSendsTheFixedStatusTextWithoutTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.requestStatus(CHAT, 30L)).thenReturn(STATUS);

        assertThat(handler.handle(msg(30, "/demandes"))).isEqualTo(STATUS);
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
        verify(agent).remember(CHAT, "/demandes", STATUS);
    }

    @Test
    void unlinkedChatGetsNoStatus() {
        when(credit.isLinked(CHAT)).thenReturn(false);

        assertThat(handler.handle(msg(31, "/demandes"))).isEqualTo(TelegramUpdateHandler.NOT_LINKED);
        assertThat(handler.handle(msg(32, "Où en est ma demande ?"))).isEqualTo(TelegramUpdateHandler.NOT_LINKED);
        verifyNoInteractions(agent);
    }

    @Test
    void clearFollowUpQuestionIsAnsweredByTheCode() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.requestStatus(CHAT, 33L)).thenReturn(STATUS);

        assertThat(handler.handle(msg(33, "Où en est ma demande ?"))).isEqualTo(STATUS);
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
    }

    @Test
    void statusRequestedThroughTheLlmIsSentVerbatimNotRephrased() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.reply("Est-ce que le conseiller a regardé mon dossier de prêt ?", CHAT, 34L)).thenReturn("OK, voici vos demandes...");
        when(agent.statusCalledByTheLlm(CHAT)).thenReturn(Optional.of(STATUS));

        String reply = handler.handle(msg(34, "Est-ce que le conseiller a regardé mon dossier de prêt ?"));

        assertThat(reply).isEqualTo(STATUS);
        verify(agent).replaceLastReply(CHAT, STATUS);
    }

    @Test
    void statusRefusalIsNotShownRaw() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.requestStatus(CHAT, 35L)).thenReturn("REFUS : Compte Telegram non relie");

        assertThat(handler.handle(msg(35, "/demandes"))).isEqualTo(TelegramReplies.STATUS_UNAVAILABLE);
    }

    // ------------------------------------------------------------------ releves mensuels

    @Test
    void statementsAreTheFixedTextOfTheToolWithoutTheLlm() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.monthlyStatements(anyLong(), anyLong())).thenReturn("Vos relevés mensuels (2) :");

        assertThat(handler.handle(msg(40, "/releves"))).isEqualTo("Vos relevés mensuels (2) :");
        assertThat(handler.handle(msg(41, "Je voudrais mes relevés bancaires"))).isEqualTo("Vos relevés mensuels (2) :");
        verify(agent, never()).reply(anyString(), anyLong(), anyLong());
    }

    @Test
    void aStatementOfAGivenMonthGoesThroughTheLlmButTheToolTextIsSentVerbatim() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.reply("mon relevé de novembre", CHAT, 42L)).thenReturn("OK");
        when(agent.statementsCalledByTheLlm(CHAT)).thenReturn(Optional.of("Votre relevé mensuel :"));

        assertThat(handler.handle(msg(42, "mon relevé de novembre"))).isEqualTo("Votre relevé mensuel :");
        verify(agent).replaceLastReply(CHAT, "Votre relevé mensuel :");
    }

    @Test
    void unlinkedChatGetsNoStatementAndARefusalIsNotShownRaw() {
        when(credit.isLinked(CHAT)).thenReturn(false);
        assertThat(handler.handle(msg(43, "/releves"))).isEqualTo(TelegramUpdateHandler.NOT_LINKED);
        verifyNoInteractions(agent);

        when(credit.isLinked(CHAT)).thenReturn(true);
        when(agent.monthlyStatements(CHAT, 44L)).thenReturn("REFUS : indisponible");
        assertThat(handler.handle(msg(44, "/releves"))).isEqualTo(TelegramReplies.STATEMENTS_UNAVAILABLE);
    }

    @Test
    void confirmationOfAPendingDraftStillComesFirst() {
        when(credit.isLinked(CHAT)).thenReturn(true);
        when(credit.pendingDraft(CHAT)).thenReturn(Optional.of(DRAFT));
        when(agent.confirmDraft(CHAT, 36L)).thenReturn("DEMANDE ENREGISTREE : reference CR-2026-0011");

        assertThat(handler.handle(msg(36, "oui"))).contains("CR-2026-0011");
        verify(agent, never()).requestStatus(anyLong(), anyLong());
    }

    @Test
    void whenCreditServiceIsDownNothingFallsBackToTheAgent() {
        when(credit.isLinked(CHAT)).thenThrow(new CreditServiceUnavailableException("down", null));

        assertThat(handler.handle(msg(8, "Bonjour"))).isEqualTo(TelegramUpdateHandler.UNAVAILABLE);
        verifyNoInteractions(agent);
    }
}
