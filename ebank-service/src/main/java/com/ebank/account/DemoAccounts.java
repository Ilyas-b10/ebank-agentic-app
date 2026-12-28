package com.ebank.account;

import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Donnees fictives d'un compte : des operations sur les trois mois passes (pour les releves mensuels), puis les
 * operations du jour du demarrage.
 * <p>
 * La base d'ebank-service est en memoire, alors que les releves sont conserves par statement-service. L'identifiant
 * d'un compte et les operations d'un mois donne sont donc identiques a chaque redemarrage : relancer le job pour le
 * meme mois retrouve les memes comptes.
 */
final class DemoAccounts {

    static final int PAST_MONTHS = 3;

    private DemoAccounts() {
    }

    static String accountId(long customerId, AccountType type) {
        return UUID.nameUUIDFromBytes(("ebank-demo-" + customerId + "-" + type).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** Compte ouvert avant la premiere operation, avec son solde initial. */
    static BankAccount account(long customerId, AccountType type, double initialBalance, Instant now, ZoneId zone) {
        Instant opened = YearMonth.from(now.atZone(zone)).minusMonths(PAST_MONTHS).atDay(1).atTime(8, 0).atZone(zone).toInstant();
        return new BankAccount(accountId(customerId, type), Date.from(opened), initialBalance, "MAD", type, customerId);
    }

    /** Operations dans l'ordre chronologique. Le compte epargne du client 4 est inactif les mois passes (pas de releve). */
    static List<AccountOperation> operations(BankAccount account, Instant now, ZoneId zone) {
        long customerId = account.getCustomerId();
        boolean current = account.getType() == AccountType.CURRENT_ACCOUNT;
        List<AccountOperation> list = new ArrayList<>();
        if (current || customerId != 4) {
            YearMonth thisMonth = YearMonth.from(now.atZone(zone));
            for (int back = PAST_MONTHS; back >= 1; back--) {
                YearMonth month = thisMonth.minusMonths(back);
                int m = month.getMonthValue();
                if (current) {
                    list.add(op(account, at(month.atDay(2), 9, zone), 8000 + 500 * customerId, OperationType.CREDIT, "Salaire"));
                    list.add(op(account, at(month.atDay(5), 10, zone), 2500, OperationType.DEBIT, "Loyer"));
                    list.add(op(account, at(month.atDay(12), 18, zone), 350.75 + 10 * m, OperationType.DEBIT, "Courses"));
                    list.add(op(account, at(month.atDay(20), 11, zone), 600, OperationType.CREDIT, "Remboursement mutuelle"));
                    list.add(op(account, at(month.atEndOfMonth(), 23, zone), 120.40, OperationType.DEBIT, "Abonnement internet"));
                } else {
                    list.add(op(account, at(month.atDay(3), 9, zone), 1000 + 50 * m, OperationType.CREDIT, "Versement épargne"));
                    list.add(op(account, at(month.atDay(18), 15, zone), 200, OperationType.DEBIT, "Retrait guichet"));
                }
            }
        }
        for (int i = 1; i <= 3; i++) {
            list.add(op(account, now, 1000 * i, OperationType.CREDIT, "Initial credit #" + i));
            list.add(op(account, now, 300 * i, OperationType.DEBIT, "Initial debit #" + i));
        }
        return list;
    }

    private static Instant at(LocalDate day, int hour, ZoneId zone) {
        return day.atTime(hour, 30).atZone(zone).toInstant();
    }

    private static AccountOperation op(BankAccount account, Instant date, double amount, OperationType type, String label) {
        return new AccountOperation(null, Date.from(date), amount, type, label, account);
    }
}
