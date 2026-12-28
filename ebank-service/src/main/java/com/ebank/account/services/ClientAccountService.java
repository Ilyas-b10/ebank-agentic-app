package com.ebank.account.services;

import com.ebank.account.dto.AccountOperationDto;
import com.ebank.account.dto.BankAccountDto;
import com.ebank.account.dto.ClientAccountDtos.MyAccountsDto;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferRequest;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferResult;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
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

    /** Longueur maximale du motif facultatif d'un virement. */
    static final int MAX_TRANSFER_LABEL = 80;

    protected final BankAccountRepository accounts;
    protected final AccountOperationRepository operations;
    protected final BankAccountService bank;

    public ClientAccountService(BankAccountRepository accounts, AccountOperationRepository operations,
                                BankAccountService bank) {
        this.accounts = accounts;
        this.operations = operations;
        this.bank = bank;
    }

    /**
     * Virement entre deux comptes DU CLIENT : les deux comptes doivent lui appartenir (404 sinon), etre differents
     * et dans la meme devise, et le solde de la source doit suffire (400). Enregistre un debit sur la source et un
     * credit sur la destination dans une seule transaction (BankAccountService), avec les evenements Kafka habituels.
     * Les deux comptes sont verrouilles (ordre fixe : pas d'interblocage) avant la verification du solde.
     */
    @Transactional
    public OwnTransferResult transfer(Long customerId, OwnTransferRequest request) {
        if (request == null) {
            throw badRequest("Corps manquant");
        }
        String source = trimToNull(request.sourceAccountId());
        String destination = trimToNull(request.destinationAccountId());
        if (source == null || destination == null) {
            throw badRequest("Le compte à débiter et le compte à créditer sont obligatoires");
        }
        if (source.equals(destination)) {
            throw badRequest("Le compte à débiter et le compte à créditer doivent être différents");
        }
        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0) {
            throw badRequest("Le montant doit être strictement positif");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw badRequest("Le montant ne peut pas avoir plus de 2 décimales");
        }
        String label = cleanLabel(request.description());

        // verrous dans un ordre fixe, puis controle d'appartenance (404 identique pour inexistant / autre client)
        for (String id : source.compareTo(destination) < 0 ? List.of(source, destination) : List.of(destination, source)) {
            accounts.findForUpdate(id);
        }
        BankAccount from = ownedAccount(customerId, source);
        BankAccount to = ownedAccount(customerId, destination);
        if (from.getCurrency() != null && to.getCurrency() != null && !from.getCurrency().equals(to.getCurrency())) {
            throw badRequest("Les deux comptes doivent être dans la même devise");
        }
        double value = amount.doubleValue();
        if (from.getBalance() < value) {
            throw badRequest("Solde insuffisant sur le compte à débiter (disponible : "
                    + String.format(java.util.Locale.FRANCE, "%,.2f", from.getBalance()) + " " + from.getCurrency() + ")");
        }
        String suffix = label == null ? "" : " - " + label;
        bank.transfer(source, destination, value,
                "Virement vers " + describe(to) + suffix, "Virement depuis " + describe(from) + suffix);
        BankAccount fromAfter = bank.getAccount(source);
        BankAccount toAfter = bank.getAccount(destination);
        return new OwnTransferResult("SUCCESS", source, destination, value, from.getCurrency(),
                fromAfter.getBalance(), toAfter.getBalance());
    }

    /** « compte épargne ····1a2b » */
    static String describe(BankAccount account) {
        String type = account.getType() == AccountType.SAVING_ACCOUNT ? "compte épargne" : "compte courant";
        String id = account.getId().replace("-", "");
        return type + " ····" + id.substring(Math.max(0, id.length() - 4));
    }

    static String cleanLabel(String raw) {
        String label = trimToNull(raw == null ? null : raw.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " "));
        if (label != null && label.length() > MAX_TRANSFER_LABEL) {
            throw badRequest("Le motif ne peut pas dépasser " + MAX_TRANSFER_LABEL + " caractères");
        }
        return label;
    }

    static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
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
    public BankAccount ownedAccount(Long customerId, String accountId) {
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
