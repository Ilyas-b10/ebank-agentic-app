package com.ebank.credit.dto;

import com.ebank.credit.services.CreditRules;

import java.math.BigDecimal;

/** Bornes de saisie exposees au front : le formulaire affiche et verifie les memes regles que le serveur. */
public record CreditRulesDto(BigDecimal amountMax, int durationMin, int durationMax) {
    public static CreditRulesDto from(CreditRules rules) {
        return new CreditRulesDto(rules.amount().max(), rules.duration().min(), rules.duration().max());
    }
}
