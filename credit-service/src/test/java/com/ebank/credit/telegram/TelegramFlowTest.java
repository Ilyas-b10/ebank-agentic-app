package com.ebank.credit.telegram;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.repositories.CreditRequestRepository;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.services.CreditRules;
import com.ebank.credit.services.ReferenceGenerator;
import com.ebank.credit.services.ReferenceSequenceInitializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Liaison Telegram et depot en deux temps (brouillon puis confirmation), imposes cote serveur. */
@DataJpaTest(properties = "spring.cloud.config.enabled=false")
@Import({TelegramLinkService.class, CreditDraftService.class, CreditStatusService.class, CreditRequestService.class, ReferenceGenerator.class,
        ReferenceSequenceInitializer.class, TelegramFlowTest.Config.class})
class TelegramFlowTest {

    private static final Instant T0 = Instant.parse("2026-03-10T09:00:00Z");
    private static final long CHAT = 777000111L;
    private static final long OTHER_CHAT = 777000222L;

    @TestConfiguration
    @EnableConfigurationProperties({CreditRules.class, TelegramRules.class})
    static class Config {
        @Bean
        TestClock clock() {
            return new TestClock(T0);
        }
    }

    @Autowired TelegramLinkService links;
    @Autowired CreditDraftService drafts;
    @Autowired CreditRequestRepository requests;
    @Autowired CreditDraftRepository draftRepository;
    @Autowired TestClock clock;
    @Autowired CreditStatusService status;
    @Autowired CreditRequestService creditRequests;

    @BeforeEach
    void reset() {
        clock.set(T0);
    }

    // ------------------------------------------------------------------ liaison

    @Test
    void codeIsSingleUseAndLinksTheChatToTheCodeOwner() {
        String code = links.generateCode(1L).code();
        assertThat(code).hasSize(8).matches("[" + TelegramLinkService.ALPHABET + "]+");

        links.link(CHAT, code.toLowerCase().substring(0, 4) + "-" + code.substring(4));   // saisie tolerante

        assertThat(links.clientIdOfChat(CHAT)).contains(1L);
        assertStatus(() -> links.link(OTHER_CHAT, code), HttpStatus.BAD_REQUEST);         // deja utilise
        assertThat(links.clientIdOfChat(OTHER_CHAT)).isEmpty();
    }

    @Test
    void expiredCodeIsRejected() {
        String code = links.generateCode(1L).code();
        clock.advance(Duration.ofMinutes(10));

        assertStatus(() -> links.link(CHAT, code), HttpStatus.BAD_REQUEST);
        assertThat(links.clientIdOfChat(CHAT)).isEmpty();
    }

    @Test
    void newCodeInvalidatesThePreviousOne() {
        String first = links.generateCode(1L).code();
        String second = links.generateCode(1L).code();

        assertStatus(() -> links.link(CHAT, first), HttpStatus.BAD_REQUEST);
        links.link(CHAT, second);
        assertThat(links.clientIdOfChat(CHAT)).contains(1L);
    }

    @Test
    void tooManyFailuresBlockTheChatEvenWithAValidCode() {
        for (int i = 0; i < 5; i++) {
            assertStatus(() -> links.link(CHAT, "ZZZZZZZZ"), HttpStatus.BAD_REQUEST);
        }
        String code = links.generateCode(1L).code();
        assertStatus(() -> links.link(CHAT, code), HttpStatus.TOO_MANY_REQUESTS);

        clock.advance(Duration.ofMinutes(16));                                           // fenetre ecoulee
        links.link(CHAT, links.generateCode(1L).code());
        assertThat(links.clientIdOfChat(CHAT)).contains(1L);
    }

    @Test
    void aClientHasAtMostOneChatAndAChatOneClient() {
        links.link(CHAT, links.generateCode(1L).code());
        links.link(OTHER_CHAT, links.generateCode(1L).code());                            // client 1 change de chat
        assertThat(links.clientIdOfChat(CHAT)).isEmpty();
        assertThat(links.clientIdOfChat(OTHER_CHAT)).contains(1L);

        links.link(OTHER_CHAT, links.generateCode(2L).code());                            // le chat passe au client 2
        assertThat(links.clientIdOfChat(OTHER_CHAT)).contains(2L);
        assertThat(links.linkOfClient(1L)).isEmpty();
    }

    // ------------------------------------------------------------------ brouillon / confirmation

    @Test
    void unlinkedChatCanNeitherPrepareNorConfirm() {
        assertStatus(() -> drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60), HttpStatus.FORBIDDEN);
        assertStatus(() -> drafts.confirm(CHAT, 11L), HttpStatus.FORBIDDEN);
        assertThat(requests.count()).isZero();
    }

    @Test
    void draftIsNotARequest() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);

        assertThat(requests.count()).isZero();
        assertThat(draftRepository.findByChatId(CHAT)).isPresent();
    }

    @Test
    void invalidValuesAreRejectedWithTheSameRulesAsTheWeb() {
        linkClient1();
        assertStatus(() -> drafts.prepare(CHAT, 10L, BigDecimal.ZERO, 60), HttpStatus.BAD_REQUEST);
        assertStatus(() -> drafts.prepare(CHAT, 10L, new BigDecimal("5000000.01"), 60), HttpStatus.BAD_REQUEST);
        assertStatus(() -> drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 400), HttpStatus.BAD_REQUEST);
        assertThat(draftRepository.findByChatId(CHAT)).isEmpty();
    }

    @Test
    void confirmationInTheSameMessageAsTheDraftIsRefused() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);

        assertStatus(() -> drafts.confirm(CHAT, 10L), HttpStatus.CONFLICT);
        assertThat(requests.count()).isZero();
    }

    @Test
    void confirmationFromALaterMessageCreatesOneTelegramRequestForTheLinkedClient() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("75000.50"), 48);

        var first = drafts.confirm(CHAT, 12L);
        var again = drafts.confirm(CHAT, 13L);                                            // « oui » repete

        assertThat(first.reference()).matches("CR-2026-\\d{4}");
        assertThat(again.reference()).isEqualTo(first.reference());
        assertThat(again.alreadyConfirmed()).isTrue();
        List<CreditRequest> all = requests.findAll();
        assertThat(all).hasSize(1);
        CreditRequest created = all.get(0);
        assertThat(created.getClientId()).isEqualTo(1L);
        assertThat(created.getChannel()).isEqualTo(Channel.TELEGRAM);
        assertThat(created.getStatus()).isEqualTo(CreditStatus.EN_ATTENTE);
        assertThat(created.getAmount()).isEqualByComparingTo("75000.50");
        assertThat(created.getDurationMonths()).isEqualTo(48);
    }

    @Test
    void aNewDraftReplacesThePreviousOne() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);
        drafts.prepare(CHAT, 11L, new BigDecimal("80000"), 72);

        drafts.confirm(CHAT, 12L);
        assertThat(requests.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getAmount()).isEqualByComparingTo("80000"));
    }

    @Test
    void abandonedDraftExpiresAndCreatesNothing() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);
        clock.advance(Duration.ofMinutes(15));

        assertStatus(() -> drafts.confirm(CHAT, 11L), HttpStatus.CONFLICT);
        assertThat(requests.count()).isZero();
        assertThat(draftRepository.findByChatId(CHAT)).isEmpty();
    }

    @Test
    void purgeRemovesExpiredDrafts() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);
        clock.advance(Duration.ofMinutes(16));

        drafts.purgeExpired();

        assertThat(draftRepository.count()).isZero();
        assertThat(requests.count()).isZero();
    }

    @Test
    void cancelledDraftCannotBeConfirmed() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);

        assertThat(drafts.cancel(CHAT)).isTrue();
        assertStatus(() -> drafts.confirm(CHAT, 11L), HttpStatus.CONFLICT);
        assertThat(requests.count()).isZero();
    }

    @Test
    void unlinkingRemovesTheDraftAndAccess() {
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("50000"), 60);

        links.unlink(1L);

        assertThat(draftRepository.findByChatId(CHAT)).isEmpty();
        assertStatus(() -> drafts.confirm(CHAT, 11L), HttpStatus.FORBIDDEN);
        assertThat(requests.count()).isZero();
    }

    @Test
    void pendingDraftIsVisibleUntilConfirmedExpiredOrCancelled() {
        assertThat(drafts.pending(CHAT)).isEmpty();                                       // chat non relie
        linkClient1();
        assertThat(drafts.pending(CHAT)).isEmpty();

        drafts.prepare(CHAT, 10L, new BigDecimal("80000"), 60);
        assertThat(drafts.pending(CHAT)).hasValueSatisfying(d -> {
            assertThat(d.getAmount()).isEqualByComparingTo("80000");
            assertThat(d.getSourceMessageId()).isEqualTo(10L);
        });
        drafts.confirm(CHAT, 11L);
        assertThat(drafts.pending(CHAT)).isEmpty();                                       // confirme

        drafts.prepare(CHAT, 20L, new BigDecimal("30000"), 24);
        clock.advance(Duration.ofMinutes(15));
        assertThat(drafts.pending(CHAT)).isEmpty();                                       // expire

        drafts.prepare(CHAT, 30L, new BigDecimal("30000"), 24);
        drafts.cancel(CHAT);
        assertThat(drafts.pending(CHAT)).isEmpty();                                       // annule
    }

    // ------------------------------------------------------------------ suivi des demandes (phase 6)

    @Test
    void statusListsOnlyTheRequestsOfTheClientLinkedToTheChat() {
        assertStatus(() -> status.statusText(CHAT), HttpStatus.FORBIDDEN);                // chat non relie
        creditRequests.submit(1L, new BigDecimal("80000"), 60, Channel.ANGULAR);
        creditRequests.submit(2L, new BigDecimal("55555"), 24, Channel.ANGULAR);          // autre client
        linkClient1();
        drafts.prepare(CHAT, 10L, new BigDecimal("30000"), 24);                          // brouillon : pas une demande

        String text = status.statusText(CHAT);

        assertThat(status.requestsOfChat(CHAT)).extracting(r -> r.getClientId()).containsOnly(1L);
        assertThat(text).startsWith("Votre demande de crédit :").contains("80 000,00 MAD sur 60 mois")
                .doesNotContain("55 555").doesNotContain("30 000");
        assertStatus(() -> status.statusText(OTHER_CHAT), HttpStatus.FORBIDDEN);
    }

    private void linkClient1() {
        links.link(CHAT, links.generateCode(1L).code());
    }

    private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }
}
