package com.ebank.credit.web;

import com.ebank.credit.simulation.CreditSimulationDto;
import com.ebank.credit.simulation.CreditSimulator;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Simulateur (aucune donnee enregistree, aucun identifiant client) : mensualite et cout total pour un montant et
 * une duree, avec les memes regles que le depot (GET /api/credits/rules). 400 si la saisie sort des regles.
 */
@RestController
@RequestMapping("/api/credits/simulation")
public class CreditSimulationController {

    private final CreditSimulator simulator;

    public CreditSimulationController(CreditSimulator simulator) {
        this.simulator = simulator;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CLIENT', 'CONSEILLER')")
    public CreditSimulationDto simulate(@RequestParam(required = false) BigDecimal amount,
                                        @RequestParam(required = false) Integer durationMonths) {
        return simulator.simulate(amount, durationMonths);
    }
}
