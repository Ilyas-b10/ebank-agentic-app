package com.ebank.account;

import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;

import java.time.Instant;
import java.time.ZoneId;

@SpringBootApplication
@EnableFeignClients
public class EbankServiceApplication {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    public static void main(String[] args) {
        SpringApplication.run(EbankServiceApplication.class, args);
    }

    /**
     * Donnees de test : les customerId 1 a 4 correspondent aux clients inseres
     * par le CommandLineRunner de customer-service (IDs auto-incrementes 1..4).
     */
    @Bean
    CommandLineRunner start(BankAccountRepository bankAccountRepository,
                            AccountOperationRepository accountOperationRepository) {
        return args -> {
            for (long customerId = 1; customerId <= 4; customerId++) {
                createAccountWithOperations(bankAccountRepository, accountOperationRepository,
                        customerId, AccountType.CURRENT_ACCOUNT, 10000 * customerId);
                createAccountWithOperations(bankAccountRepository, accountOperationRepository,
                        customerId, AccountType.SAVING_ACCOUNT, 20000 * customerId);
            }
            bankAccountRepository.findAll().forEach(a ->
                    System.out.println("Account inserted : " + a.getId() + " - customerId=" + a.getCustomerId()
                            + " - " + a.getType() + " - balance=" + a.getBalance()));
        };
    }

    private void createAccountWithOperations(BankAccountRepository bankAccountRepository,
                                             AccountOperationRepository accountOperationRepository,
                                             Long customerId, AccountType type, double initialBalance) {
        Instant now = Instant.now();
        BankAccount account = DemoAccounts.account(customerId, type, initialBalance, now, ZONE);
        bankAccountRepository.save(account);

        double balance = initialBalance;
        for (AccountOperation operation : DemoAccounts.operations(account, now, ZONE)) {
            accountOperationRepository.save(operation);
            balance += operation.getType() == OperationType.CREDIT ? operation.getAmount() : -operation.getAmount();
        }
        account.setBalance(Math.round(balance * 100.0) / 100.0);
        bankAccountRepository.save(account);
    }
}
