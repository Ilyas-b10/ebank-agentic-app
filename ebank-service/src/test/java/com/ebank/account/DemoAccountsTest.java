package com.ebank.account;

import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Les donnees d'un mois passe ne dependent pas de la date de demarrage du service. */
class DemoAccountsTest {

    static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    static List<String> november(String now) {
        Instant instant = Instant.parse(now);
        BankAccount account = DemoAccounts.account(1, AccountType.CURRENT_ACCOUNT, 10_000, instant, ZONE);
        return DemoAccounts.operations(account, instant, ZONE).stream()
                .filter(o -> YearMonth.from(o.getOperationDate().toInstant().atZone(ZONE)).equals(YearMonth.of(2026, 11)))
                .map(o -> account.getId() + o.getOperationDate().toInstant() + o.getType() + o.getAmount()).toList();
    }

    @Test
    void aPastMonthIsIdenticalAfterARestart() {
        assertThat(november("2026-12-28T10:00:00Z")).hasSize(5).isEqualTo(november("2027-01-15T10:00:00Z"));
    }

    @Test
    void oneAccountHasNoOperationInThePastMonths() {
        Instant now = Instant.parse("2026-12-28T10:00:00Z");
        BankAccount idle = DemoAccounts.account(4, AccountType.SAVING_ACCOUNT, 80_000, now, ZONE);
        assertThat(DemoAccounts.operations(idle, now, ZONE)).extracting(AccountOperation::getOperationDate)
                .allMatch(d -> d.toInstant().equals(now));
    }
}
