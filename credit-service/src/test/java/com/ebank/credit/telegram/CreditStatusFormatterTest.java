package com.ebank.credit.telegram;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Texte fixe du suivi des demandes (envoye tel quel par le bot). */
class CreditStatusFormatterTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    @Test
    void noRequest() {
        assertThat(CreditStatusFormatter.format(List.of(), ZONE)).isEqualTo("""
                Vous n'avez encore aucune demande de crédit.
                Pour en déposer une, indiquez le montant souhaité (en MAD) et la durée (en mois).""");
    }

    @Test
    void eachStatusIsShownWithItsDetailsAndTheRefusalReason() {
        CreditRequest pending = request("CR-2026-0010", "80000", 60, Channel.TELEGRAM, "2026-12-20T10:00:00Z");
        CreditRequest accepted = request("CR-2026-0004", "120000", 84, Channel.ANGULAR, "2026-12-01T10:00:00Z");
        accepted.decide(CreditStatus.ACCEPTEE, null, Instant.parse("2026-12-02T09:00:00Z"));
        CreditRequest refused = request("CR-2026-0002", "99999", 12, Channel.ANGULAR, "2026-11-30T23:30:00Z");
        refused.decide(CreditStatus.REFUSEE, "Taux d'endettement trop élevé", Instant.parse("2026-12-01T08:00:00Z"));

        assertThat(CreditStatusFormatter.format(List.of(pending, accepted, refused), ZONE)).isEqualTo("""
                Vos demandes de crédit (3) :

                CR-2026-0010 — 80 000,00 MAD sur 60 mois
                Déposée le 20/12/2026 via Telegram
                Statut : en attente d'étude par un conseiller

                CR-2026-0004 — 120 000,00 MAD sur 84 mois
                Déposée le 01/12/2026 sur le site web
                Statut : acceptée le 02/12/2026

                CR-2026-0002 — 99 999,00 MAD sur 12 mois
                Déposée le 01/12/2026 sur le site web
                Statut : refusée le 01/12/2026
                Motif : Taux d'endettement trop élevé""");   // 23:30 UTC = 00:30 a Casablanca (UTC+1)
    }

    @Test
    void onlyTheTenMostRecentAreListed() {
        List<CreditRequest> many = new ArrayList<>();
        for (int i = 12; i >= 1; i--) {
            many.add(request("CR-2026-%04d".formatted(i), "1000", 12, Channel.ANGULAR, "2026-12-%02dT10:00:00Z".formatted(i)));
        }

        String text = CreditStatusFormatter.format(many, ZONE);

        assertThat(text).startsWith("Vos demandes de crédit (12) :").contains("CR-2026-0012", "CR-2026-0003")
                .doesNotContain("CR-2026-0002", "CR-2026-0001")
                .endsWith("(10 plus récentes sur 12 : l'historique complet est dans votre espace client.)");
    }

    private static CreditRequest request(String ref, String amount, int months, Channel channel, String at) {
        return new CreditRequest(ref, 1L, new BigDecimal(amount), months, channel, Instant.parse(at));
    }
}
