package com.ebank.account.services;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationCategory;
import com.ebank.account.enums.OperationType;
import com.ebank.account.events.OperationEvent;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.server.ResponseStatusException;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Chaque operation produit un OperationEvent (type, categorie, compte, montant, date) ; un echec n'en produit aucun. */
class BankAccountServiceEventsTest {

    private final BankAccountRepository accounts = mock(BankAccountRepository.class);
    private final AccountOperationRepository operations = mock(AccountOperationRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final BankAccountService service =
            new BankAccountService(accounts, operations, mock(CustomerRestClient.class), events);
    private final AtomicLong ids = new AtomicLong();

    private BankAccount a1;
    private BankAccount a2;

    @BeforeEach
    void setUp() {
        a1 = account("A1", 7L, 1000);
        a2 = account("A2", 8L, 50);
        when(accounts.findForUpdate("A1")).thenReturn(Optional.of(a1));
        when(accounts.findForUpdate("A2")).thenReturn(Optional.of(a2));
        when(accounts.save(any(BankAccount.class))).thenAnswer(i -> i.getArgument(0));
        when(operations.save(any(AccountOperation.class))).thenAnswer(i -> {
            AccountOperation op = i.getArgument(0);
            op.setId(ids.incrementAndGet());
            return op;
        });
    }

    @Test
    void depositPublishesACreditEvent() {
        service.credit("A1", 250, "Depot guichet");

        OperationEvent e = single();
        assertThat(e.accountId()).isEqualTo("A1");
        assertThat(e.customerId()).isEqualTo(7L);
        assertThat(e.type()).isEqualTo(OperationType.CREDIT);
        assertThat(e.category()).isEqualTo(OperationCategory.DEPOSIT);
        assertThat(e.amount()).isEqualTo(250);
        assertThat(e.currency()).isEqualTo("MAD");
        assertThat(e.operationId()).isEqualTo(1L);
        assertThat(e.operationDate()).isNotNull();
        assertThat(e.eventId()).isNotBlank();
        assertThat(e.transferId()).isNull();
    }

    @Test
    void withdrawalPublishesADebitEvent() {
        service.debit("A1", 100, "Retrait DAB");

        OperationEvent e = single();
        assertThat(e.type()).isEqualTo(OperationType.DEBIT);
        assertThat(e.category()).isEqualTo(OperationCategory.WITHDRAWAL);
    }

    @Test
    void transferPublishesTwoLinkedLegs() {
        service.transfer("A1", "A2", 300);

        ArgumentCaptor<OperationEvent> captor = ArgumentCaptor.forClass(OperationEvent.class);
        verify(events, times(2)).publishEvent(captor.capture());
        List<OperationEvent> legs = captor.getAllValues();
        assertThat(legs).extracting(OperationEvent::type).containsExactly(OperationType.DEBIT, OperationType.CREDIT);
        assertThat(legs).extracting(OperationEvent::accountId).containsExactly("A1", "A2");
        assertThat(legs).allSatisfy(e -> assertThat(e.category()).isEqualTo(OperationCategory.TRANSFER));
        assertThat(legs.get(0).transferId()).isNotNull().isEqualTo(legs.get(1).transferId());
    }

    @Test
    void refusedOperationsPublishNothing() {
        assertThatThrownBy(() -> service.debit("A2", 500, "trop")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.credit("A1", 0, "nul")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.transfer("A1", "A1", 10)).isInstanceOf(ResponseStatusException.class);

        verify(events, never()).publishEvent(any(Object.class));
    }

    private OperationEvent single() {
        ArgumentCaptor<OperationEvent> captor = ArgumentCaptor.forClass(OperationEvent.class);
        verify(events).publishEvent(captor.capture());
        return captor.getValue();
    }

    private static BankAccount account(String id, Long customerId, double balance) {
        BankAccount a = new BankAccount();
        a.setId(id);
        a.setCustomerId(customerId);
        a.setBalance(balance);
        a.setCurrency("MAD");
        a.setType(AccountType.CURRENT_ACCOUNT);
        a.setCreatedAt(new Date());
        return a;
    }
}
