package com.ebank.account.services;

import com.ebank.account.entities.AccountOperation;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.enums.AccountType;
import com.ebank.account.enums.OperationType;
import com.ebank.account.repositories.AccountOperationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Releve CSV des operations d'un compte DU CLIENT (appartenance verifiee par ClientAccountService : 404 sinon),
 * filtrable par dates (bornes incluses, dans le fuseau de la banque).
 * <p>
 * Format pense pour Excel en francais : UTF-8 avec BOM, separateur « ; », virgule decimale, fins de ligne CRLF.
 * Colonnes : Date ; Type ; Libellé ; Débit ; Crédit ; Solde (solde du compte apres l'operation, recalcule a partir
 * du solde actuel). Un libelle commencant par = + - @ est neutralise (injection de formule dans un tableur).
 */
@Service
@Transactional(readOnly = true)
public class StatementService {

    public record Statement(String filename, byte[] content, int operationCount) {
    }

    static final String HEADER = "Date;Type;Libellé;Débit;Crédit;Solde";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final ClientAccountService accounts;
    private final AccountOperationRepository operations;
    private final ZoneId zone;

    public StatementService(ClientAccountService accounts, AccountOperationRepository operations,
                            @Value("${ebank.statement.zone:Africa/Casablanca}") ZoneId zone) {
        this.accounts = accounts;
        this.operations = operations;
        this.zone = zone;
    }

    public Statement statement(Long customerId, String accountId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date de début doit précéder la date de fin");
        }
        BankAccount account = accounts.ownedAccount(customerId, accountId);
        Instant start = from == null ? null : from.atStartOfDay(zone).toInstant();
        Instant end = to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant();

        // Solde apres chaque operation : on remonte depuis le solde actuel (operations de la plus recente a la plus ancienne)
        List<AccountOperation> newestFirst = new ArrayList<>(operations.findByBankAccountIdOrderByIdDesc(account.getId()));
        newestFirst.sort(Comparator.comparing(AccountOperation::getId).reversed());
        List<String> rows = new ArrayList<>();
        double balanceAfter = account.getBalance();
        for (AccountOperation op : newestFirst) {
            Instant date = op.getOperationDate() == null ? null : op.getOperationDate().toInstant();
            boolean inPeriod = date != null && (start == null || !date.isBefore(start)) && (end == null || date.isBefore(end));
            if (inPeriod) {
                rows.add(row(op, date, balanceAfter));
            }
            balanceAfter -= op.getType() == OperationType.CREDIT ? op.getAmount() : -op.getAmount();
        }
        StringBuilder csv = new StringBuilder(HEADER).append("\r\n");
        for (int i = rows.size() - 1; i >= 0; i--) {          // ordre chronologique
            csv.append(rows.get(i)).append("\r\n");
        }
        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[BOM.length + body.length];
        System.arraycopy(BOM, 0, content, 0, BOM.length);
        System.arraycopy(body, 0, content, BOM.length, body.length);
        return new Statement(filename(account, from, to), content, rows.size());
    }

    private String row(AccountOperation op, Instant date, double balanceAfter) {
        boolean credit = op.getType() == OperationType.CREDIT;
        return String.join(";",
                DATE_TIME.format(date.atZone(zone)),
                credit ? "Crédit" : "Débit",
                field(op.getDescription()),
                credit ? "" : amount(op.getAmount()),
                credit ? amount(op.getAmount()) : "",
                amount(balanceAfter));
    }

    static String amount(double value) {
        return String.format(Locale.ROOT, "%.2f", ClientAccountService.round(value) + 0.0).replace('.', ',');
    }

    /** Champ texte CSV : formule neutralisee, guillemets doubles si necessaire. */
    static String field(String raw) {
        String value = raw == null ? "" : raw.replaceAll("[\\r\\n]+", " ");
        if (!value.isEmpty() && "=+-@\t".indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        if (value.contains(";") || value.contains("\"")) {
            value = "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    static String filename(BankAccount account, LocalDate from, LocalDate to) {
        String id = account.getId().replace("-", "");
        String type = account.getType() == AccountType.SAVING_ACCOUNT ? "epargne" : "courant";
        return "releve-" + type + "-" + id.substring(Math.max(0, id.length() - 4))
                + (from == null ? "" : "-du-" + from) + (to == null ? "" : "-au-" + to) + ".csv";
    }
}
