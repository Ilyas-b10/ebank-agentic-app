package com.ebank.credit.statements;

import com.ebank.credit.statements.StatementServiceClient.Statement;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Texte fixe des releves, envoye tel quel par le bot (le LLM ne reformule aucun montant). */
final class StatementFormatter {

    static final int MAX_LISTED = 6;

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH);

    private StatementFormatter() {
    }

    static String format(List<Statement> statements, YearMonth month) {
        if (statements.isEmpty()) {
            return month == null
                    ? "Vous n'avez encore aucun relevé mensuel."
                    : "Vous n'avez aucun relevé pour " + MONTH.format(month) + ".";
        }
        StringBuilder sb = new StringBuilder(statements.size() == 1 ? "Votre relevé mensuel :"
                : "Vos relevés mensuels (" + statements.size() + ") :");
        statements.stream().limit(MAX_LISTED).forEach(s -> {
            String label = MONTH.format(YearMonth.parse(s.month()));
            sb.append("\n\n").append(label.substring(0, 1).toUpperCase(Locale.FRENCH)).append(label.substring(1))
                    .append(", ").append(account(s));
            sb.append("\nSolde d'ouverture : ").append(money(s.openingBalance(), s.currency()));
            sb.append("\nCrédits : ").append(money(s.totalCredit(), s.currency()));
            sb.append("\nDébits : ").append(money(s.totalDebit(), s.currency()));
            sb.append("\nSolde de clôture : ").append(money(s.closingBalance(), s.currency()));
            sb.append("\nOpérations : ").append(s.operationCount());
        });
        if (statements.size() > MAX_LISTED) {
            sb.append("\n\n(").append(MAX_LISTED).append(" plus récents sur ").append(statements.size()).append(")");
        }
        return sb.append("\n\nLe détail et le PDF sont dans votre espace client, page « Mes relevés ».").toString();
    }

    private static String account(Statement s) {
        String id = s.accountId().replace("-", "");
        return ("SAVING_ACCOUNT".equals(s.accountType()) ? "compte épargne" : "compte courant")
                + " ····" + id.substring(Math.max(0, id.length() - 4));
    }

    private static String money(BigDecimal amount, String currency) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(amount).replace('\u202f', ' ').replace('\u00a0', ' ') + " " + currency;
    }
}
