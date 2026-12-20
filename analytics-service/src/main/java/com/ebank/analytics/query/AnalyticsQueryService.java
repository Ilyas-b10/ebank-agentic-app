package com.ebank.analytics.query;

import com.ebank.analytics.config.AnalyticsProperties;
import com.ebank.analytics.query.AnalyticsDtos.AccountTotalsDto;
import com.ebank.analytics.query.AnalyticsDtos.AccountWindowsDto;
import com.ebank.analytics.query.AnalyticsDtos.CategoryDto;
import com.ebank.analytics.query.AnalyticsDtos.SummaryDto;
import com.ebank.analytics.query.AnalyticsDtos.TimelinePointDto;
import com.ebank.analytics.query.AnalyticsDtos.WindowDto;
import com.ebank.analytics.streams.OperationCategory;
import com.ebank.analytics.streams.OperationStats;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.kstream.Windowed;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.WindowStoreIterator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lecture des fenetres calculees par Kafka Streams et regroupement pour le tableau de bord.
 * Une fenetre est retenue si son debut est dans [from, to].
 */
@Service
public class AnalyticsQueryService {

    static final Duration DEFAULT_PERIOD = Duration.ofHours(24);

    private final AccountStore store;
    private final AnalyticsProperties props;
    private final Clock clock;

    public AnalyticsQueryService(AccountStore store, AnalyticsProperties props, Clock clock) {
        this.store = store;
        this.props = props;
        this.clock = clock;
    }

    public SummaryDto summary(Instant from, Instant to) {
        Period p = period(from, to);
        Duration bucket = bucketFor(p);
        OperationStats totals = OperationStats.EMPTY;
        Map<String, OperationStats> byAccount = new HashMap<>();
        TreeMap<Instant, OperationStats> byBucket = emptyBuckets(p, bucket);

        try (KeyValueIterator<Windowed<String>, OperationStats> it = store.get().fetchAll(p.from(), p.to())) {
            while (it.hasNext()) {
                KeyValue<Windowed<String>, OperationStats> w = it.next();
                OperationStats stats = w.value;
                totals = totals.plus(stats);
                byAccount.merge(w.key.key(), stats, OperationStats::plus);
                byBucket.merge(bucketStart(w.key.window().startTime(), bucket), stats, OperationStats::plus);
            }
        }

        List<CategoryDto> categories = List.of(
                CategoryDto.of(OperationCategory.DEPOSIT, totals.deposits()),
                CategoryDto.of(OperationCategory.WITHDRAWAL, totals.withdrawals()),
                CategoryDto.of(OperationCategory.TRANSFER, totals.transfersOut()));
        List<TimelinePointDto> timeline = byBucket.entrySet().stream()
                .map(e -> new TimelinePointDto(e.getKey(), e.getValue().count(),
                        e.getValue().debit().total(), e.getValue().credit().total()))
                .toList();
        List<AccountTotalsDto> top = byAccount.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<String, OperationStats> e) -> e.getValue().count()).reversed()
                        .thenComparing(e -> e.getValue().debit().total().add(e.getValue().credit().total()), Comparator.reverseOrder())
                        .thenComparing(Map.Entry::getKey))
                .limit(5)
                .map(e -> new AccountTotalsDto(e.getKey(), e.getValue().count(),
                        e.getValue().debit().total(), e.getValue().credit().total()))
                .toList();

        return new SummaryDto(p.from(), p.to(), props.windowSize().toString(), bucket.toString(), totals,
                totals.credit().total().subtract(totals.debit().total()), byAccount.size(), categories, timeline, top);
    }

    public AccountWindowsDto account(String accountId, Instant from, Instant to) {
        Period p = period(from, to);
        List<WindowDto> windows = new ArrayList<>();
        OperationStats totals = OperationStats.EMPTY;
        try (WindowStoreIterator<OperationStats> it = store.get().fetch(accountId, p.from(), p.to())) {
            while (it.hasNext()) {
                KeyValue<Long, OperationStats> w = it.next();
                Instant start = Instant.ofEpochMilli(w.key);
                windows.add(new WindowDto(start, start.plus(props.windowSize()), w.value));
                totals = totals.plus(w.value);
            }
        }
        return new AccountWindowsDto(accountId, p.from(), p.to(), props.windowSize().toString(), totals, windows);
    }

    // ------------------------------------------------------------------ periode et pas de la serie

    record Period(Instant from, Instant to) {
        Duration length() {
            return Duration.between(from, to);
        }
    }

    Period period(Instant from, Instant to) {
        Instant end = to != null ? to : clock.instant();
        Instant start = from != null ? from : end.minus(DEFAULT_PERIOD);
        if (!start.isBefore(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from doit etre anterieur a to");
        }
        if (Duration.between(start, end).compareTo(props.retention()) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Periode trop longue : " + props.retention().toDays() + " jours au maximum (retention des fenetres)");
        }
        // fenetre contenant "from" incluse : debut aligne sur la taille des fenetres
        long size = props.windowSize().toMillis();
        return new Period(Instant.ofEpochMilli(Math.floorDiv(start.toEpochMilli(), size) * size), end);
    }

    /** <= 3 h : une barre par fenetre ; <= 3 jours : par heure ; au-dela : par jour. */
    Duration bucketFor(Period p) {
        if (p.length().compareTo(Duration.ofHours(3)) <= 0) {
            return props.windowSize();
        }
        return p.length().compareTo(Duration.ofDays(3)) <= 0 ? Duration.ofHours(1) : Duration.ofDays(1);
    }

    Instant bucketStart(Instant t, Duration bucket) {
        if (bucket.equals(Duration.ofDays(1))) {
            return t.atZone(props.zone()).truncatedTo(ChronoUnit.DAYS).toInstant();
        }
        long size = bucket.toMillis();
        return Instant.ofEpochMilli(Math.floorDiv(t.toEpochMilli(), size) * size);
    }

    /** Serie continue (pas de trou dans le graphique) de la premiere a la derniere tranche de la periode. */
    private TreeMap<Instant, OperationStats> emptyBuckets(Period p, Duration bucket) {
        TreeMap<Instant, OperationStats> buckets = new TreeMap<>();
        Instant t = bucketStart(p.from(), bucket);
        Instant last = bucketStart(p.to(), bucket);
        while (!t.isAfter(last)) {
            buckets.put(t, OperationStats.EMPTY);
            t = bucket.equals(Duration.ofDays(1))
                    ? t.atZone(props.zone()).plusDays(1).toInstant()
                    : t.plus(bucket);
        }
        return buckets;
    }
}
