package com.ebank.account.services;

import com.ebank.account.dto.MonthlyActivityDtos.MonthlyActivity;
import com.ebank.account.dto.MonthlyActivityDtos.MonthlyActivityPage;
import com.ebank.account.dto.MonthlyActivityDtos.MonthlyOperation;
import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import com.ebank.account.repositories.BankAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * Comptes ayant enregistre au moins une operation pendant un mois, avec ces operations et le solde de fin de mois.
 * Le solde de fin de mois est le solde actuel, diminue de l'effet des operations posterieures au mois.
 */
@Service
public class MonthlyActivityService {

    private final BankAccountRepository accounts;
    private final AccountOperationRepository operations;
    private final ZoneId zone;

    public MonthlyActivityService(BankAccountRepository accounts, AccountOperationRepository operations,
                                  @Value("${ebank.statement.zone:Africa/Casablanca}") ZoneId zone) {
        this.accounts = accounts;
        this.operations = operations;
        this.zone = zone;
    }

    /** Lecture sur un instantane de la base : solde et operations restent coherents si un virement passe entre-temps. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MonthlyActivityPage activity(YearMonth month, int page, int size) {
        Instant start = month.atDay(1).atStartOfDay(zone).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
        Page<String> ids = operations.findActiveAccountIds(Date.from(start), Date.from(end), PageRequest.of(page, size));
        List<MonthlyActivity> result = ids.getContent().stream()
                .map(id -> accounts.findById(id).orElseThrow())
                .map(account -> activity(account, start, end))
                .toList();
        return new MonthlyActivityPage(month.toString(), page, ids.hasNext(), ids.getTotalElements(), result);
    }

    private MonthlyActivity activity(BankAccount account, Instant start, Instant end) {
        BigDecimal closing = money(account.getBalance());
        List<MonthlyOperation> ofMonth = new ArrayList<>();
        for (AccountOperation op : operations.findByBankAccountIdOrderByIdDesc(account.getId())) {
            Instant date = op.getOperationDate().toInstant();
            BigDecimal amount = money(op.getAmount());
            if (!date.isBefore(end)) {
                closing = op.getType() == OperationType.CREDIT ? closing.subtract(amount) : closing.add(amount);
            } else if (!date.isBefore(start)) {
                ofMonth.add(new MonthlyOperation(op.getId(), date, op.getType(), amount, op.getDescription()));
            }
        }
        ofMonth.sort(Comparator.comparing(MonthlyOperation::date).thenComparing(MonthlyOperation::id));
        return new MonthlyActivity(account.getId(), account.getCustomerId(), account.getType(), account.getCurrency(),
                closing, ofMonth);
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
