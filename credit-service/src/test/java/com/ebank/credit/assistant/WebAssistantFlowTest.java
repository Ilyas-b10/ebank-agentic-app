package com.ebank.credit.assistant;

import com.ebank.credit.enums.Channel;
import com.ebank.credit.mcp.CreditMcpTools;
import com.ebank.credit.repositories.CreditRequestRepository;
import com.ebank.credit.security.WebIdentityResolver;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.services.CreditRules;
import com.ebank.credit.services.ReferenceGenerator;
import com.ebank.credit.services.ReferenceSequenceInitializer;
import com.ebank.credit.telegram.CreditDraftService;
import com.ebank.credit.telegram.CreditStatusService;
import com.ebank.credit.telegram.TelegramLinkService;
import com.ebank.credit.telegram.TelegramRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * Assistant IA web : les outils MCP de credit avec l'identite web (jeton de l'utilisateur), memes regles que
 * Telegram (brouillon, confirmation depuis un message posterieur), et Telegram toujours fonctionnel a cote.
 */
@DataJpaTest(properties = "spring.cloud.config.enabled=false")
@Import({WebCreditDraftService.class, CreditMcpTools.class, CreditDraftService.class, CreditStatusService.class,
        TelegramLinkService.class, CreditRequestService.class, ReferenceGenerator.class,
        ReferenceSequenceInitializer.class, WebAssistantFlowTest.Config.class})
class WebAssistantFlowTest {

    static final Instant T0 = Instant.parse("2026-03-10T09:00:00Z");
    static final String TOKEN_1 = "jeton-client1";
    static final String TOKEN_2 = "jeton-client2";

    /** Horloge reglable. */
    static class MutableClock extends Clock {
        Instant now = T0;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @TestConfiguration
    @EnableConfigurationProperties({CreditRules.class, TelegramRules.class})
    static class Config {
        @Bean
        MutableClock clock() {
            return new MutableClock();
        }
    }

    @MockitoBean WebIdentityResolver identity;

    @Autowired CreditMcpTools tools;
    @Autowired WebCreditDraftService webDrafts;
    @Autowired WebCreditDraftRepository webDraftRepository;
    @Autowired CreditRequestRepository requests;
    @Autowired TelegramLinkService links;
    @Autowired MutableClock clock;

    @BeforeEach
    void setUp() {
        clock.now = T0;
        doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session web invalide ou expirée : reconnectez-vous")).when(identity).clientId(anyString());
        doReturn(1L).when(identity).clientId(TOKEN_1);
        doReturn(2L).when(identity).clientId(TOKEN_2);
    }

    @Test
    void webDraftThenConfirmationInALaterMessageCreatesAWebRequestForTheTokenOwner() {
        String draft = tools.preparerDemandeCredit(null, 100L, TOKEN_1, new BigDecimal("75000"), 48);
        assertThat(draft).startsWith("BROUILLON PRET").containsPattern("75.000,00 MAD").contains("48 mois");
        assertThat(requests.count()).as("un brouillon n'est pas une demande").isZero();
        assertThat(webDrafts.pending(1L)).get().satisfies(d -> assertThat(d.getSourceMessageId()).isEqualTo(100L));

        assertThat(tools.confirmerDemandeCredit(null, 100L, TOKEN_1))
                .as("meme message que le brouillon").startsWith("REFUS : Confirmation refusée");
        String confirmed = tools.confirmerDemandeCredit(null, 101L, TOKEN_1);

        assertThat(confirmed).startsWith("DEMANDE ENREGISTREE : reference CR-2026-");
        var created = requests.findByClientIdOrderBySubmittedAtDesc(1L);
        assertThat(created).singleElement().satisfies(r -> {
            assertThat(r.getAmount()).isEqualByComparingTo("75000");
            assertThat(r.getDurationMonths()).isEqualTo(48);
            assertThat(r.getChannel()).isEqualTo(Channel.ANGULAR);
        });
        assertThat(tools.confirmerDemandeCredit(null, 102L, TOKEN_1)).as("idempotent").startsWith("DEMANDE DEJA ENREGISTREE");
        assertThat(requests.count()).isEqualTo(1);
        assertThat(webDrafts.pending(1L)).isEmpty();
    }

    @Test
    void aClientNeverSeesNorConfirmsAnotherClientsDraft() {
        tools.preparerDemandeCredit(null, 100L, TOKEN_1, new BigDecimal("75000"), 48);

        assertThat(tools.confirmerDemandeCredit(null, 200L, TOKEN_2)).startsWith("REFUS : Aucun brouillon en cours");
        assertThat(tools.annulerDemandeCredit(null, 200L, TOKEN_2)).startsWith("Aucun brouillon en cours");
        assertThat(webDrafts.pending(1L)).isPresent();
        assertThat(requests.count()).isZero();
    }

    @Test
    void invalidOrMissingIdentityIsRefusedWithoutAnyEffect() {
        assertThat(tools.preparerDemandeCredit(null, 100L, "jeton-falsifie", new BigDecimal("1000"), 12))
                .isEqualTo("REFUS : Session web invalide ou expirée : reconnectez-vous");
        assertThat(tools.preparerDemandeCredit(null, 100L, null, new BigDecimal("1000"), 12))
                .isEqualTo("REFUS : Client non identifié");
        assertThat(tools.preparerDemandeCredit(777L, 100L, TOKEN_1, new BigDecimal("1000"), 12))
                .as("deux identites").startsWith("REFUS : Identité ambiguë");
        assertThat(tools.consulterMesDemandes(777L, 1L, TOKEN_1)).startsWith("REFUS : Identité ambiguë");
        assertThat(webDraftRepository.count()).isZero();
        assertThat(requests.count()).isZero();
    }

    @Test
    void sameValidationRulesAsTheOtherChannels() {
        assertThat(tools.preparerDemandeCredit(null, 1L, TOKEN_1, new BigDecimal("5000000.01"), 60)).startsWith("REFUS : Le montant ne peut pas dépasser");
        assertThat(tools.preparerDemandeCredit(null, 1L, TOKEN_1, new BigDecimal("1000"), 361)).startsWith("REFUS : La durée doit être comprise entre 6 et 360");
        assertThat(tools.preparerDemandeCredit(null, 1L, TOKEN_1, new BigDecimal("10.555"), 12)).startsWith("REFUS : Le montant ne peut pas avoir plus de 2");
        assertThat(tools.preparerDemandeCredit(null, null, TOKEN_1, new BigDecimal("1000"), 12)).startsWith("REFUS : messageId obligatoire");
        assertThat(webDraftRepository.count()).isZero();
    }

    @Test
    void draftExpiresAndCanBeCancelled() {
        tools.preparerDemandeCredit(null, 1L, TOKEN_1, new BigDecimal("1000"), 12);
        assertThat(tools.annulerDemandeCredit(null, 2L, TOKEN_1)).startsWith("BROUILLON ANNULE");
        assertThat(tools.confirmerDemandeCredit(null, 3L, TOKEN_1)).startsWith("REFUS : Aucun brouillon en cours");

        tools.preparerDemandeCredit(null, 4L, TOKEN_1, new BigDecimal("1000"), 12);
        clock.now = T0.plus(Duration.ofMinutes(15));
        assertThat(webDrafts.pending(1L)).isEmpty();
        assertThat(tools.confirmerDemandeCredit(null, 5L, TOKEN_1)).startsWith("REFUS : Le brouillon a expiré");
        assertThat(webDraftRepository.count()).as("brouillon expire supprime").isZero();
        assertThat(requests.count()).isZero();
    }

    @Test
    void statusListsOnlyTheTokenOwnersRequests() {
        tools.preparerDemandeCredit(null, 1L, TOKEN_2, new BigDecimal("20000"), 24);
        tools.confirmerDemandeCredit(null, 2L, TOKEN_2);

        assertThat(tools.consulterMesDemandes(null, 3L, TOKEN_1)).startsWith("Vous n'avez encore aucune demande");
        assertThat(tools.consulterMesDemandes(null, 3L, TOKEN_2)).startsWith("Votre demande de crédit :")
                .contains("20 000,00 MAD sur 24 mois").contains("sur le site web");
    }

    @Test
    void telegramStillWorksAlongsideTheWebIdentity() {
        long chat = 555000111L;
        links.link(chat, links.generateCode(1L).code());
        tools.preparerDemandeCredit(null, 10L, TOKEN_1, new BigDecimal("1000"), 12);        // brouillon web du client 1

        assertThat(tools.preparerDemandeCredit(chat, 20L, new BigDecimal("3000"), 36)).startsWith("BROUILLON PRET");
        assertThat(tools.confirmerDemandeCredit(chat, 21L)).startsWith("DEMANDE ENREGISTREE");
        assertThat(requests.findByClientIdOrderBySubmittedAtDesc(1L)).singleElement()
                .satisfies(r -> assertThat(r.getChannel()).isEqualTo(Channel.TELEGRAM));
        assertThat(webDrafts.pending(1L)).as("brouillons independants").isPresent();
        assertThat(tools.consulterMesDemandes(chat, 22L)).contains("via Telegram");
    }
}
