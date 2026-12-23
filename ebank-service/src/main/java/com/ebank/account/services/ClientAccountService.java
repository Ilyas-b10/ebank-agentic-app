package com.ebank.account.services;

import com.ebank.account.dto.AccountOperationDto;
import com.ebank.account.dto.BankAccountDto;
import com.ebank.account.dto.ClientAccountDtos.MyAccountsDto;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;

/**
 * Espace client : uniquement les comptes du client dont l'identite a ete resolue a partir du jeton par l'appelant
 * (CurrentCustomerResolver). Un compte qui n'existe pas et un compte d'un autre client repondent tous deux 404,
 * avec le meme message : le client ne peut pas deviner l'existence des comptes des autres.
 */
@Service
@Transactional(readOnly = true)
public class ClientAccountService {

    public static final String DEFAULT_CURRENCY = "MAD";

    protected final BankAccountRepository accounts;
    protected final AccountOperationRepository operations;

    public ClientAccountService(BankAccountRepository accounts, AccountOperationRepository operations) {
        this.accounts = accounts;
        this.operations = operations;
    }

    /** Comptes du client et solde total (comptes en MAD, la devise de reference). */
    public MyAccountsDto myAccounts(Long customerId) {
        List<BankAccountDto> list = accounts.findByCustomerId(customerId).stream()
                .sorted(Comparator.comparing((BankAccount a) -> a.getType() == null ? "" : a.getType().name())
                        .thenComparing(BankAccount::getId))
                .map(a -> toDto(a, false, null))
                .toList();
        double total = list.stream()
                .filter(a -> a.getCurrency() == null || DEFAULT_CURRENCY.equals(a.getCurrency()))
                .mapToDouble(BankAccountDto::getBalance)
                .sum();
        return new MyAccountsDto(round(total), DEFAULT_CURRENCY, list.size(), list);
    }

    /** Un compte du client avec son historique (du plus recent au plus ancien), filtrable par type. */
    public BankAccountDto myAccount(Long customerId, String accountId, OperationType type) {
        return toDto(ownedAccount(customerId, accountId), true, type);
    }

    /** Compte du client ; 404 s'il n'existe pas ou appartient a un autre client. */
    BankAccount ownedAccount(Long customerId, String accountId) {
        if (customerId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Client non identifié");
        }
        return accounts.findById(accountId == null ? "" : accountId)
                .filter(a -> customerId.equals(a.getCustomerId()))
                .orElseThrow(() -> notFound(accountId));
    }

    static ResponseStatusException notFound(String accountId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte " + accountId + " introuvable");
    }

    private BankAccountDto toDto(BankAccount account, boolean withOperations, OperationType type) {
        BankAccountDto dto = new BankAccountDto(account.getId(),
                account.getCreatedAt() != null ? account.getCreatedAt().toInstant().toString() : null,
                account.getBalance(), account.getCurrency(), account.getType(), account.getCustomerId());
        if (withOperations) {
            dto.setOperations(operations.findByBankAccountIdOrderByIdDesc(account.getId()).stream()
                    .filter(o -> type == null || o.getType() == type)
                    .map(ClientAccountService::toOperationDto)
                    .toList());
        }
        return dto;
    }

    static AccountOperationDto toOperationDto(AccountOperation o) {
        return new AccountOperationDto(o.getId(),
                o.getOperationDate() != null ? o.getOperationDate().toInstant().toString() : null,
                o.getAmount(), o.getType(), o.getDescription());
    }

    static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
