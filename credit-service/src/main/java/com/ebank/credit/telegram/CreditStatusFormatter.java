package com.ebank.credit.telegram;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Texte fixe du suivi des demandes, produit par le code (le bot l'envoie tel quel, le LLM ne le reformule pas).
 * Les 10 demandes les plus recentes sont listees ; l'historique complet reste dans l'espace client.
 */
public final class CreditStatusFormatter {

    static final int MAX_LISTED = 10;

    static final String NONE = "Vous n'avez encore aucune demande de crédit.\n"
            + "Pour en déposer une, indiquez le montant souhaité (en MAD) et la durée (en mois).";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private CreditStatusFormatter() {
    }

    public static String format(List<CreditRequest> requests, ZoneId zone) {
        if (requests.isEmpty()) {
            return NONE;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(requests.size() == 1 ? "Votre demande de crédit :" : "Vos demandes de crédit (" + requests.size() + ") :");
        requests.stream().limit(MAX_LISTED).forEach(r -> {
            sb.append("\n\n").append(r.getReference()).append(" — ").append(money(r.getAmount()))
                    .append(" sur ").append(r.getDurationMonths()).append(" mois");
            sb.append("\nDéposée le ").append(date(r.getSubmittedAt(), zone))
                    .append(r.getChannel() == Channel.TELEGRAM ? " via Telegram" : " sur le site web");
            switch (r.getStatus()) {
                case EN_ATTENTE -> sb.append("\nStatut : en attente d'étude par un conseiller");
                case ACCEPTEE -> {
                    sb.append("\nStatut : acceptée le ").append(date(r.getDecidedAt(), zone));
                    if (r.getDecisionReason() != null && !r.getDecisionReason().isBlank()) {
                        sb.append("\nMotif : ").append(r.getDecisionReason().trim());
                    }
                }
                case REFUSEE -> {
                    sb.append("\nStatut : refusée le ").append(date(r.getDecidedAt(), zone));
                    String reason = r.getDecisionReason();
                    sb.append("\nMotif : ").append(reason == null || reason.isBlank() ? "non précisé" : reason.trim());
                }
            }
        });
        if (requests.size() > MAX_LISTED) {
            sb.append("\n\n(").append(MAX_LISTED).append(" plus récentes sur ").append(requests.size())
                    .append(" : l'historique complet est dans votre espace client.)");
        }
        return sb.toString();
    }

    static String money(BigDecimal amount) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(amount).replace('\u202f', ' ').replace('\u00a0', ' ') + " MAD";
    }

    private static String date(Instant instant, ZoneId zone) {
        return instant == null ? "—" : DATE.format(instant.atZone(zone));
    }
}
