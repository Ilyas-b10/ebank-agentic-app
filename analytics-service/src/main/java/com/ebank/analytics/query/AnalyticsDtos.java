package com.ebank.analytics.query;

import com.ebank.analytics.streams.Amount;
import com.ebank.analytics.streams.OperationCategory;
import com.ebank.analytics.streams.OperationStats;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    /**
     * Indicateurs d'une periode, tous comptes confondus.
     *
     * @param windowSize taille des fenetres Kafka Streams (ISO-8601, ex. PT1M)
     * @param bucket     pas de la serie temporelle (ISO-8601) : la fenetre, l'heure ou le jour selon la periode
     * @param categories un virement compte une seule fois (sa jambe sortante)
     */
    public record SummaryDto(Instant from, Instant to, String windowSize, String bucket, OperationStats totals,
                             BigDecimal net, int activeAccounts, List<CategoryDto> categories,
                             List<TimelinePointDto> timeline, List<AccountTotalsDto> topAccounts) {
    }

    public record CategoryDto(OperationCategory category, long count, BigDecimal total) {
        static CategoryDto of(OperationCategory category, Amount a) {
            return new CategoryDto(category, a.count(), a.total());
        }
    }

    public record TimelinePointDto(Instant start, long count, BigDecimal debitTotal, BigDecimal creditTotal) {
    }

    public record AccountTotalsDto(String accountId, long count, BigDecimal debitTotal, BigDecimal creditTotal) {
    }

    /** Fenetres d'un compte (fenetres vides omises). */
    public record AccountWindowsDto(String accountId, Instant from, Instant to, String windowSize,
                                    OperationStats totals, List<WindowDto> windows) {
    }

    public record WindowDto(Instant start, Instant end, OperationStats stats) {
    }
}
