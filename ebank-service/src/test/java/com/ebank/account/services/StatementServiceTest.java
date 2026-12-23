package com.ebank.account.services;

import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Releve CSV : comptes du client uniquement, filtre par dates, soldes recalcules, format Excel FR. */
class StatementServiceTest {

    static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    final BankAccountRepository accounts = mock(BankAccountRepository.class);
    final AccountOperationRepository operations = mock(AccountOperationRepository.class);
    final ClientAccountService clientAccounts = new ClientAccountService(accounts, operations, mock(BankAccountService.class));
    final StatementService service = new StatementService(clientAccounts, operations, ZONE);

    BankAccount account;

    @BeforeEach
    void setUp() {
        account = new BankAccount("ab12-cd34", new Date(), 1150.50, "MAD", AccountType.CURRENT_ACCOUNT, 1L);
        BankAccount other = new BankAccount("zz99", new Date(), 5, "MAD", AccountType.CURRENT_ACCOUNT, 2L);
        when(accounts.findById(anyString())).thenReturn(Optional.empty());
        when(accounts.findById("ab12-cd34")).thenReturn(Optional.of(account));
        when(accounts.findById("zz99")).thenReturn(Optional.of(other));
        // 1 000 initiaux, +500 le 05/01, -300 le 20/01, -49,50 le 03/02 (libelle a risque) => 1 150,50
        when(operations.findByBankAccountIdOrderByIdDesc("ab12-cd34")).thenReturn(List.of(
                op(3, "2026-02-03T10:00:00Z", 49.50, OperationType.DEBIT, "=HYPERLINK(\"x\";\"y\")"),
                op(2, "2026-01-20T23:30:00Z", 300, OperationType.DEBIT, "Retrait DAB"),
                op(1, "2026-01-05T08:15:00Z", 500, OperationType.CREDIT, "Dépôt guichet")));
    }

    AccountOperation op(long id, String date, double amount, OperationType type, String label) {
        return new AccountOperation(id, Date.from(Instant.parse(date)), amount, type, label, account);
    }

    static List<String> lines(StatementService.Statement s) {
        byte[] c = s.content();
        assertThat(Arrays.copyOf(c, 3)).containsExactly(0xEF, 0xBB, 0xBF);            // BOM UTF-8 pour Excel
        String text = new String(c, 3, c.length - 3, StandardCharsets.UTF_8);
        assertThat(text).endsWith("\r\n");
        return List.of(text.split("\r\n"));
    }

    @Test
    void fullStatementIsChronologicalWithRunningBalance() {
        var statement = service.statement(1L, "ab12-cd34", null, null);

        assertThat(statement.operationCount()).isEqualTo(3);
        assertThat(statement.filename()).isEqualTo("releve-courant-cd34.csv");
        assertThat(lines(statement)).containsExactly(
                "Date;Type;Libellé;Débit;Crédit;Solde",
                "05/01/2026 09:15;Crédit;Dépôt guichet;;500,00;1500,00",
                "21/01/2026 00:30;Débit;Retrait DAB;300,00;;1200,00",
                "03/02/2026 11:00;Débit;\"'=HYPERLINK(\"\"x\"\";\"\"y\"\")\";49,50;;1150,50");
    }

    @Test
    void datesAreInclusiveInTheBankTimeZone() {
        // 20/01 23:30 UTC = 21/01 00:30 a Casablanca (UTC+1) : l'operation est du 21
        var january21 = service.statement(1L, "ab12-cd34", LocalDate.of(2026, 1, 21), LocalDate.of(2026, 1, 21));
        assertThat(lines(january21)).hasSize(2).last().asString().startsWith("21/01/2026 00:30;Débit;Retrait DAB");

        var january = service.statement(1L, "ab12-cd34", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertThat(january.operationCount()).isEqualTo(2);
        assertThat(january.filename()).isEqualTo("releve-courant-cd34-du-2026-01-01-au-2026-01-31.csv");

        var fromFebruary = service.statement(1L, "ab12-cd34", LocalDate.of(2026, 2, 1), null);
        assertThat(lines(fromFebruary)).hasSize(2).last().asString().endsWith(";1150,50");
    }

    @Test
    void emptyPeriodGivesOnlyTheHeader() {
        var none = service.statement(1L, "ab12-cd34", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));
        assertThat(none.operationCount()).isZero();
        assertThat(lines(none)).containsExactly(StatementService.HEADER);
    }

    @Test
    void anotherClientsAccountIs404AndInvertedPeriodIs400() {
        assertThatThrownBy(() -> service.statement(1L, "zz99", null, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.statement(1L, "ab12-cd34", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void csvFieldsAreEscaped() {
        assertThat(StatementService.field("a;b")).isEqualTo("\"a;b\"");
        assertThat(StatementService.field("+33 600")).isEqualTo("'+33 600");
        assertThat(StatementService.field("-1")).isEqualTo("'-1");
        assertThat(StatementService.field("@SUM")).isEqualTo("'@SUM");
        assertThat(StatementService.field("ligne\r\nsuivante")).isEqualTo("ligne suivante");
        assertThat(StatementService.field(null)).isEmpty();
        assertThat(StatementService.amount(-0.001)).isEqualTo("0,00");
    }
}
