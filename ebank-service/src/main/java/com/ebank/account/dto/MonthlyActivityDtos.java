package com.ebank.account.dto;

import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Operations d'un mois par compte, lues par le job Spring Batch de statement-service (role SERVICE). */
public final class MonthlyActivityDtos {

    private MonthlyActivityDtos() {
    }

    /** Une page de comptes ayant au moins une operation dans le mois, tries par identifiant. */
    public record MonthlyActivityPage(String month, int page, boolean hasNext, long totalAccounts,
                                      List<MonthlyActivity> accounts) {
    }

    /** @param closingBalance solde du compte a la fin du mois (apres la derniere operation du mois) */
    public record MonthlyActivity(String accountId, Long customerId, AccountType accountType, String currency,
                                  BigDecimal closingBalance, List<MonthlyOperation> operations) {
    }

    /** Operation du mois, de la plus ancienne a la plus recente. */
    public record MonthlyOperation(Long id, Instant date, OperationType type, BigDecimal amount, String description) {
    }
}
