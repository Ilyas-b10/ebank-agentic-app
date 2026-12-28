package com.ebank.credit.statements;

import com.ebank.credit.statements.StatementServiceClient.Statement;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Releves d'un client deja identifie, mis en texte pour les assistants. */
@Service
public class StatementTextService {

    private final StatementServiceClient client;

    public StatementTextService(StatementServiceClient client) {
        this.client = client;
    }

    /** @param month AAAA-MM, ou vide pour tous les mois */
    public String text(Long customerId, String month) {
        YearMonth wanted = parse(month);
        List<Statement> statements = client.ofCustomer(customerId).stream()
                .filter(s -> wanted == null || wanted.toString().equals(s.month()))
                .toList();
        return StatementFormatter.format(statements, wanted);
    }

    private static YearMonth parse(String month) {
        if (month == null || month.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mois invalide (format attendu : AAAA-MM)");
        }
    }
}
