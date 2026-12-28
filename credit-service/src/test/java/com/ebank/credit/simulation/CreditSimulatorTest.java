package com.ebank.credit.simulation;

import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.services.CreditRules;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Mensualites constantes, memes regles que le depot (5 000 000 MAD au plus, 6 a 360 mois). */
class CreditSimulatorTest {

    static final CreditRules RULES = new CreditRules(new CreditRules.Amount(new BigDecimal("5000000")),
            new CreditRules.Duration(6, 360));

    static CreditSimulator simulator(String annualRate) {
        CreditRequestService credits = new CreditRequestService(null, null, RULES, Clock.systemUTC());
        return new CreditSimulator(credits, new SimulationRules(new BigDecimal(annualRate)));
    }

    @Test
    void monthlyPaymentAndTotalCostAtTheConfiguredRate() {
        var s = simulator("5.5").simulate(new BigDecimal("100000"), 60);

        assertThat(s.amount()).isEqualByComparingTo("100000.00");
        assertThat(s.durationMonths()).isEqualTo(60);
        assertThat(s.annualRate()).isEqualByComparingTo("5.5");
        assertThat(s.monthlyPayment()).isEqualByComparingTo("1910.12");
        assertThat(s.totalRepaid()).isEqualByComparingTo("114607.20");
        assertThat(s.totalCost()).isEqualByComparingTo("14607.20");
    }

    @Test
    void boundsOfTheRulesAreAccepted() {
        var max = simulator("5.5").simulate(new BigDecimal("5000000"), 360);
        assertThat(max.monthlyPayment()).isEqualByComparingTo("28389.45");
        assertThat(max.totalCost()).isEqualByComparingTo("5220202.00");

        var min = simulator("5.5").simulate(new BigDecimal("1000"), 6);
        assertThat(min.monthlyPayment()).isEqualByComparingTo("169.35");
        assertThat(min.totalCost()).isEqualByComparingTo("16.10");
    }

    @Test
    void zeroRateSplitsTheAmountWithoutCost() {
        var s = simulator("0").simulate(new BigDecimal("1200"), 12);
        assertThat(s.monthlyPayment()).isEqualByComparingTo("100.00");
        assertThat(s.totalCost()).isEqualByComparingTo("0");
    }

    @Test
    void inputsOutsideTheDepositRulesAreRefusedLikeADeposit() {
        CreditSimulator simulator = simulator("5.5");
        for (Object[] bad : new Object[][]{
                {null, 60}, {"0", 60}, {"-10", 60}, {"100.123", 60}, {"5000000.01", 60},
                {"1000", null}, {"1000", 5}, {"1000", 361}}) {
            BigDecimal amount = bad[0] == null ? null : new BigDecimal((String) bad[0]);
            assertThatThrownBy(() -> simulator.simulate(amount, (Integer) bad[1]))
                    .as("montant %s, duree %s", bad[0], bad[1])
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
    }
}
