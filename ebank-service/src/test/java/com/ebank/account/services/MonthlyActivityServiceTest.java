package com.ebank.account.services;

import com.ebank.account.dto.MonthlyActivityDtos.MonthlyActivity;
import com.ebank.account.dto.MonthlyActivityDtos.MonthlyOperation;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** Source du job des releves : comptes actifs du mois seulement, bornes du mois a l'heure de Casablanca, solde de fin. */
@DataJpaTest(properties = "spring.cloud.config.enabled=false")
@Import(MonthlyActivityService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MonthlyActivityServiceTest {

    @Autowired MonthlyActivityService service;
    @Autowired BankAccountRepository accounts;
    @Autowired AccountOperationRepository operations;

    BankAccount a;

    @BeforeEach
    void data() {
        operations.deleteAll();
        accounts.deleteAll();
        // 1 000 au depart, +500 en janvier, -100,10 en janvier (31/01 23:30 a Casablanca), +50 le 01/02 => 1 449,90
        a = accounts.save(new BankAccount("a", new Date(), 1449.90, "MAD", AccountType.CURRENT_ACCOUNT, 1L));
        op(a, "2026-01-05T08:00:00Z", 500, OperationType.CREDIT);
        op(a, "2026-01-31T22:30:00Z", 100.10, OperationType.DEBIT);
        op(a, "2026-02-01T00:30:00Z", 50, OperationType.CREDIT);
        BankAccount b = accounts.save(new BankAccount("b", new Date(), 10, "MAD", AccountType.SAVING_ACCOUNT, 2L));
        op(b, "2026-01-10T08:00:00Z", 10, OperationType.CREDIT);
        BankAccount idle = accounts.save(new BankAccount("c", new Date(), 70, "MAD", AccountType.SAVING_ACCOUNT, 2L));
        op(idle, "2026-02-10T08:00:00Z", 70, OperationType.CREDIT);
    }

    void op(BankAccount account, String date, double amount, OperationType type) {
        operations.save(new AccountOperation(null, Date.from(Instant.parse(date)), amount, type, "op", account));
    }

    @Test
    void onlyAccountsWithAnOperationInTheMonthAreReturnedPageByPage() {
        var first = service.activity(YearMonth.of(2026, 1), 0, 1);
        var second = service.activity(YearMonth.of(2026, 1), 1, 1);

        assertThat(first.totalAccounts()).isEqualTo(2);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.accounts()).extracting(MonthlyActivity::accountId).containsExactly("a");
        assertThat(second.accounts()).extracting(MonthlyActivity::accountId).containsExactly("b");
        assertThat(second.hasNext()).isFalse();
        assertThat(service.activity(YearMonth.of(2025, 12), 0, 50).accounts()).isEmpty();
    }

    @Test
    void closingBalanceIgnoresLaterOperationsAndOperationsAreChronological() {
        MonthlyActivity january = service.activity(YearMonth.of(2026, 1), 0, 50).accounts().get(0);

        assertThat(january.closingBalance()).isEqualByComparingTo("1399.90");
        assertThat(january.operations()).extracting(MonthlyOperation::type)
                .containsExactly(OperationType.CREDIT, OperationType.DEBIT);
        assertThat(january.operations().get(1).amount()).isEqualByComparingTo("100.10");
    }
}
