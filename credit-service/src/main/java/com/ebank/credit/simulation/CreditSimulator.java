package com.ebank.credit.simulation;

import com.ebank.credit.services.CreditRequestService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Simulateur de credit a mensualites constantes : M = P * r / (1 - (1 + r)^-n), r = taux annuel / 12.
 * Memes regles de saisie que le depot (CreditRequestService.validate : montant, decimales, plafond, duree) :
 * une simulation acceptee peut donc toujours etre deposee telle quelle.
 */
@Service
public class CreditSimulator {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal TWELVE_HUNDRED = BigDecimal.valueOf(1200);

    private final CreditRequestService credits;
    private final SimulationRules rules;

    public CreditSimulator(CreditRequestService credits, SimulationRules rules) {
        this.credits = credits;
        this.rules = rules;
    }

    public CreditSimulationDto simulate(BigDecimal amount, Integer durationMonths) {
        credits.validate(amount, durationMonths);
        BigDecimal principal = amount.setScale(2, RoundingMode.UNNECESSARY);
        int n = durationMonths;
        BigDecimal annualRate = rules.annualRate();
        BigDecimal monthly;
        if (annualRate.signum() == 0) {
            monthly = principal.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
        } else {
            BigDecimal r = annualRate.divide(TWELVE_HUNDRED, MC);
            BigDecimal growth = BigDecimal.ONE.add(r, MC).pow(n, MC);
            monthly = principal.multiply(r, MC).multiply(growth, MC)
                    .divide(growth.subtract(BigDecimal.ONE, MC), MC)
                    .setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal totalRepaid = monthly.multiply(BigDecimal.valueOf(n));
        BigDecimal totalCost = totalRepaid.subtract(principal).max(BigDecimal.ZERO.setScale(2));
        return new CreditSimulationDto(principal, n, annualRate, monthly, totalRepaid, totalCost);
    }
}
