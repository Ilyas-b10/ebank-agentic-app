package com.ebank.account.services;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferRequest;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.events.OperationEvent;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Espace client : seulement les comptes du client du jeton ; le compte d'un autre client est un 404. */
class ClientAccountServiceTest {

    static final long ME = 1L;
    static final long OTHER = 2L;

    final BankAccountRepository accounts = mock(BankAccountRepository.class);
    final AccountOperationRepository operations = mock(AccountOperationRepository.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final BankAccountService bank = new BankAccountService(accounts, operations, mock(CustomerRestClient.class), events);
    final ClientAccountService service = new ClientAccountService(accounts, operations, bank);
    /** Operations enregistrees par le service (virements). */
    final List<AccountOperation> saved = new ArrayList<>();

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
        when(accounts.findForUpdate(anyString())).thenAnswer(i -> accounts.findById(i.getArgument(0)));
        when(accounts.save(any(BankAccount.class))).thenAnswer(i -> i.getArgument(0));
        when(operations.save(any(AccountOperation.class))).thenAnswer(i -> {
            AccountOperation op = i.getArgument(0);
            op.setId(100L + saved.size());
            saved.add(op);
            return op;
        });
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

    static void assertStatus(Runnable action, HttpStatus status, String reasonPart) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(status);
            assertThat(e.getReason()).contains(reasonPart);
        });
    }

    // ------------------------------------------------------------------ mes comptes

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
        assertStatus(() -> service.myAccount(ME, "X9", null), HttpStatus.NOT_FOUND, "Compte X9 introuvable");
        assertStatus(() -> service.myAccount(ME, "NOPE", null), HttpStatus.NOT_FOUND, "Compte NOPE introuvable");
    }

    // ------------------------------------------------------------------ virement entre ses comptes

    static OwnTransferRequest transfer(String from, String to, String amount, String label) {
        return new OwnTransferRequest(from, to, amount == null ? null : new BigDecimal(amount), label);
    }

    @Test
    void transferBetweenMyAccountsRecordsADebitAndACredit() {
        var result = service.transfer(ME, transfer("C1", "S1", "500.50", "  Epargne   mensuelle "));

        assertThat(result.status()).isEqualTo("SUCCESS");
        assertThat(result.sourceBalance()).isEqualTo(999.75);
        assertThat(result.destinationBalance()).isEqualTo(20500.50);
        assertThat(current.getBalance()).isEqualTo(999.75);
        assertThat(saving.getBalance()).isEqualTo(20500.50);
        assertThat(saved).hasSize(2);
        assertThat(saved.get(0).getType()).isEqualTo(OperationType.DEBIT);
        assertThat(saved.get(0).getBankAccount()).isSameAs(current);
        assertThat(saved.get(0).getAmount()).isEqualTo(500.50);
        assertThat(saved.get(0).getDescription()).isEqualTo("Virement vers compte épargne ····S1 - Epargne mensuelle");
        assertThat(saved.get(1).getType()).isEqualTo(OperationType.CREDIT);
        assertThat(saved.get(1).getBankAccount()).isSameAs(saving);
        assertThat(saved.get(1).getAmount()).isEqualTo(500.50);
        assertThat(saved.get(1).getDescription()).isEqualTo("Virement depuis compte courant ····C1 - Epargne mensuelle");
        verify(events, times(2)).publishEvent(any(OperationEvent.class));
        verify(accounts, atLeastOnce()).findForUpdate("C1");
        verify(accounts, atLeastOnce()).findForUpdate("S1");
    }

    @Test
    void transferToOrFromAnotherClientsAccountIsNotFoundAndChangesNothing() {
        assertStatus(() -> service.transfer(ME, transfer("C1", "X9", "10", null)), HttpStatus.NOT_FOUND, "X9");
        assertStatus(() -> service.transfer(ME, transfer("X9", "C1", "10", null)), HttpStatus.NOT_FOUND, "X9");
        assertStatus(() -> service.transfer(ME, transfer("C1", "NOPE", "10", null)), HttpStatus.NOT_FOUND, "NOPE");
        assertNothingRecorded();
        assertThat(othersAccount.getBalance()).isEqualTo(99999);
        assertThat(current.getBalance()).isEqualTo(1500.25);
    }

    @Test
    void insufficientBalanceIsRefused() {
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "1500.26", null)), HttpStatus.BAD_REQUEST,
                "Solde insuffisant");
        assertNothingRecorded();
        assertThat(current.getBalance()).isEqualTo(1500.25);
    }

    @Test
    void theWholeBalanceCanBeTransferred() {
        service.transfer(ME, transfer("C1", "S1", "1500.25", null));
        assertThat(current.getBalance()).isZero();
        assertThat(saving.getBalance()).isEqualTo(21500.25);
    }

    @Test
    void invalidTransfersAreRefused() {
        assertStatus(() -> service.transfer(ME, null), HttpStatus.BAD_REQUEST, "Corps manquant");
        assertStatus(() -> service.transfer(ME, transfer("C1", "C1", "10", null)), HttpStatus.BAD_REQUEST, "différents");
        assertStatus(() -> service.transfer(ME, transfer(" ", "S1", "10", null)), HttpStatus.BAD_REQUEST, "obligatoires");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", null, null)), HttpStatus.BAD_REQUEST, "positif");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "0", null)), HttpStatus.BAD_REQUEST, "positif");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "-5", null)), HttpStatus.BAD_REQUEST, "positif");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "1.005", null)), HttpStatus.BAD_REQUEST, "décimales");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "10", "x".repeat(81))), HttpStatus.BAD_REQUEST, "motif");
        assertNothingRecorded();
    }

    @Test
    void differentCurrenciesAreRefused() {
        saving.setCurrency("EUR");
        assertStatus(() -> service.transfer(ME, transfer("C1", "S1", "10", null)), HttpStatus.BAD_REQUEST, "devise");
        assertNothingRecorded();
    }

    private void assertNothingRecorded() {
        assertThat(saved).isEmpty();
        verify(events, never()).publishEvent(any());
    }
}
