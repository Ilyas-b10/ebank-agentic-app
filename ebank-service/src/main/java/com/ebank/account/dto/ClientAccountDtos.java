package com.ebank.account.dto;

import java.math.BigDecimal;
import java.util.List;

/** DTO de l'espace client (/api/accounts/me). Aucun ne porte d'identifiant client : il vient du jeton. */
public final class ClientAccountDtos {

    private ClientAccountDtos() {
    }

    /** Comptes du client connecte et solde total (comptes dans la devise de reference). */
    public record MyAccountsDto(double totalBalance, String currency, int count, List<BankAccountDto> accounts) {
    }

    /** Virement entre deux comptes du client connecte. description est facultative (motif affiche). */
    public record OwnTransferRequest(String sourceAccountId, String destinationAccountId, BigDecimal amount,
                                     String description) {
    }

    /** Resultat d'un virement : soldes apres operation. */
    public record OwnTransferResult(String status, String sourceAccountId, String destinationAccountId, double amount,
                                    String currency, double sourceBalance, double destinationBalance) {
    }
}
