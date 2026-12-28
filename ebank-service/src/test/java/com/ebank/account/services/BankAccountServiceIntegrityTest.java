package com.ebank.account.services;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.dto.BankAccountRequest;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Integrite des soldes : operations simultanees, montants invalides, devises. Vraies transactions sur H2. */
@DataJpaTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import=", "spring.jpa.show-sql=false"})
@Import(BankAccountService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BankAccountServiceIntegrityTest {

    @Autowired
    BankAccountService service;
    @Autowired
    BankAccountRepository accounts;
    @Autowired
    AccountOperationRepository operations;
    @MockitoBean
    CustomerRestClient customers;

    @BeforeEach
    void setUp() {
        clean();
        accounts.save(new BankAccount("A", new Date(), 1000, "MAD", AccountType.CURRENT_ACCOUNT, 1L));
        accounts.save(new BankAccount("B", new Date(), 1000, "MAD", AccountType.CURRENT_ACCOUNT, 2L));
        accounts.save(new BankAccount("E", new Date(), 1000, "EUR", AccountType.CURRENT_ACCOUNT, 2L));
    }

    @AfterEach
    void clean() {
        operations.deleteAll();
        accounts.deleteAll();
    }

    double balance(String id) {
        return accounts.findById(id).orElseThrow().getBalance();
    }

    static void assertBadRequest(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    static void inParallel(List<Runnable> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (Runnable task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void simultaneousDepositsAreAllKept() throws Exception {
        List<Runnable> tasks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tasks.add(() -> service.credit("A", 10, "depot"));
        }
        inParallel(tasks);
        assertThat(balance("A")).isEqualTo(1400);
        assertThat(operations.count()).isEqualTo(40);
    }

    @Test
    void crossedTransfersNeitherLoseMoneyNorDeadlock() throws Exception {
        List<Runnable> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tasks.add(() -> service.transfer("A", "B", 5));
            tasks.add(() -> service.transfer("B", "A", 5));
        }
        inParallel(tasks);
        assertThat(balance("A")).isEqualTo(1000);
        assertThat(balance("B")).isEqualTo(1000);
    }

    @Test
    void invalidAmountsAreRefusedAndTheBalanceIsUntouched() {
        for (double amount : new double[]{0, -5, Double.NaN, Double.POSITIVE_INFINITY, 10.001}) {
            assertBadRequest(() -> service.credit("A", amount, "x"));
            assertBadRequest(() -> service.debit("A", amount, "x"));
            assertBadRequest(() -> service.transfer("A", "B", amount));
        }
        assertThat(balance("A")).isEqualTo(1000);
        assertThat(operations.count()).isZero();
    }

    @Test
    void balancesStayRoundedToTheCent() {
        for (int i = 0; i < 10; i++) {
            service.credit("A", 0.10, "x");
        }
        assertThat(balance("A")).isEqualTo(1001.00);
        service.debit("A", 1001.00, "tout");
        assertThat(balance("A")).isZero();
    }

    @Test
    void transferBetweenTwoCurrenciesIsRefused() {
        assertBadRequest(() -> service.transfer("A", "E", 10));
        assertThat(balance("E")).isEqualTo(1000);
    }

    @Test
    void newAccountNeedsAValidBalanceAndCurrency() {
        assertBadRequest(() -> service.createAccount(new BankAccountRequest(-1, "MAD", AccountType.CURRENT_ACCOUNT, 1L)));
        assertBadRequest(() -> service.createAccount(new BankAccountRequest(Double.NaN, "MAD", AccountType.CURRENT_ACCOUNT, 1L)));
        assertBadRequest(() -> service.createAccount(new BankAccountRequest(10, "dirhams", AccountType.CURRENT_ACCOUNT, 1L)));
        assertThat(service.createAccount(new BankAccountRequest(10, " mad ", AccountType.CURRENT_ACCOUNT, 1L)).getCurrency())
                .isEqualTo("MAD");
        assertThat(service.createAccount(new BankAccountRequest(0, null, AccountType.CURRENT_ACCOUNT, 1L)).getCurrency())
                .isEqualTo("MAD");
    }
}
