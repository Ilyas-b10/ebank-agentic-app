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

import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Espace client : seulement les comptes du client du jeton ; le compte d'un autre client est un 404. */
class ClientAccountServiceTest {

    static final long ME = 1L;
    static final long OTHER = 2L;

    final BankAccountRepository accounts = mock(BankAccountRepository.class);
    final AccountOperationRepository operations = mock(AccountOperationRepository.class);
    final ClientAccountService service = new ClientAccountService(accounts, operations);

    BankAccount current;
    BankAccount saving;
    BankAccount othersAccount;

    @BeforeEach
    void setUp() {
        current = account("C1", ME, AccountType.CURRENT_ACCOUNT, 1500.25);
        saving = account("S1", ME, AccountType.SAVING_ACCOUNT, 20000);
        othersAccount = account("X9", OTHER, AccountType.CURRENT_ACCOUNT, 99999);
        when(accounts.findByCustomerId(ME)).thenReturn(List.of(saving, current));
        when(accounts.findById(anyString())).thenReturn(Optional.empty());
        when(accounts.findById("C1")).thenReturn(Optional.of(current));
        when(accounts.findById("S1")).thenReturn(Optional.of(saving));
        when(accounts.findById("X9")).thenReturn(Optional.of(othersAccount));
        when(operations.findByBankAccountIdOrderByIdDesc("C1")).thenReturn(List.of(
                op(3L, 200, OperationType.DEBIT, "Retrait DAB", current),
                op(2L, 500, OperationType.CREDIT, "Depot", current),
                op(1L, 300, OperationType.DEBIT, "Facture", current)));
    }

    static BankAccount account(String id, long customerId, AccountType type, double balance) {
        return new BankAccount(id, new Date(), balance, "MAD", type, customerId);
    }

    static AccountOperation op(long id, double amount, OperationType type, String label, BankAccount account) {
        return new AccountOperation(id, new Date(), amount, type, label, account);
    }

    @Test
    void myAccountsListsOnlyMyAccountsWithTheTotal() {
        var mine = service.myAccounts(ME);

        assertThat(mine.count()).isEqualTo(2);
        assertThat(mine.totalBalance()).isEqualTo(21500.25);
        assertThat(mine.currency()).isEqualTo("MAD");
        assertThat(mine.accounts()).extracting("id").containsExactly("C1", "S1");   // courant puis epargne
        assertThat(mine.accounts()).allSatisfy(a -> assertThat(a.getCustomerId()).isEqualTo(ME));
    }

    @Test
    void historyIsNewestFirstAndFilterable() {
        assertThat(service.myAccount(ME, "C1", null).getOperations()).extracting("id").containsExactly(3L, 2L, 1L);
        assertThat(service.myAccount(ME, "C1", OperationType.CREDIT).getOperations()).extracting("id").containsExactly(2L);
        assertThat(service.myAccount(ME, "C1", OperationType.DEBIT).getOperations()).extracting("id").containsExactly(3L, 1L);
    }

    @Test
    void anotherClientsAccountIsNotFoundLikeAMissingOne() {
        assertThatThrownBy(() -> service.myAccount(ME, "X9", null))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getReason()).isEqualTo("Compte X9 introuvable");
                });
        assertThatThrownBy(() -> service.myAccount(ME, "NOPE", null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
