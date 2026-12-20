package com.ebank.analytics.query;

import com.ebank.analytics.query.AnalyticsDtos.AccountWindowsDto;
import com.ebank.analytics.query.AnalyticsDtos.CategoryDto;
import com.ebank.analytics.query.AnalyticsDtos.SummaryDto;
import com.ebank.analytics.query.AnalyticsDtos.TimelinePointDto;
import com.ebank.analytics.streams.OperationCategory;
import com.ebank.analytics.streams.OperationsTopology;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Properties;

import static com.ebank.analytics.streams.TestEvents.PROPS;
import static com.ebank.analytics.streams.TestEvents.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Lecture des vrais stores de la topologie (TopologyTestDriver) et regroupement pour le tableau de bord. */
class AnalyticsQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private TopologyTestDriver driver;
    private TestInputTopic<String, String> input;
    private AnalyticsQueryService service;

    @BeforeEach
    void setUp() {
        StreamsBuilder builder = new StreamsBuilder();
        OperationsTopology.build(builder, PROPS, op -> { });
        Properties config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, "test");
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        driver = new TopologyTestDriver(builder.build(), config);
        input = driver.createInputTopic("ebank.operations", new StringSerializer(), new StringSerializer());
        service = new AnalyticsQueryService(() -> driver.getWindowStore(OperationsTopology.ACCOUNT_STORE), PROPS,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    @Test
    void summaryAggregatesAllAccountsAndCountsATransferOnce() {
        Instant t = NOW.minusSeconds(1800);
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 1000, t));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 200, t.plusSeconds(5)));
        input.pipeInput("A1", json("e1", "A1", "DEBIT", "TRANSFER", 300, t.plusSeconds(90), "x"));
        input.pipeInput("A2", json("e2", "A2", "CREDIT", "TRANSFER", 300, t.plusSeconds(90), "x"));
        input.pipeInput("A3", json("A3", "CREDIT", "DEPOSIT", 50, NOW.minus(Duration.ofHours(30))));  // hors periode

        SummaryDto s = service.summary(null, null);   // dernieres 24 h

        assertThat(s.totals().count()).isEqualTo(4);
        assertThat(s.totals().debit().total()).isEqualByComparingTo("500");
        assertThat(s.totals().credit().total()).isEqualByComparingTo("1300");
        assertThat(s.net()).isEqualByComparingTo("800");
        assertThat(s.activeAccounts()).isEqualTo(2);
        assertThat(s.categories()).extracting(CategoryDto::category, CategoryDto::count)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(OperationCategory.DEPOSIT, 1L),
                        org.assertj.core.groups.Tuple.tuple(OperationCategory.WITHDRAWAL, 1L),
                        org.assertj.core.groups.Tuple.tuple(OperationCategory.TRANSFER, 1L));
        assertThat(s.topAccounts().get(0).accountId()).isEqualTo("A1");
        assertThat(s.topAccounts().get(0).count()).isEqualTo(3);
        assertThat(s.windowSize()).isEqualTo("PT1M");
    }

    @Test
    void timelineIsContinuousWithABucketAdaptedToThePeriod() {
        Instant t = Instant.parse("2026-12-20T11:30:10Z");
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 100, t));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 40, t.plusSeconds(20)));

        SummaryDto lastHour = service.summary(NOW.minus(Duration.ofHours(1)), NOW);
        assertThat(lastHour.bucket()).isEqualTo("PT1M");
        assertThat(lastHour.timeline()).hasSize(61);             // 11:00 .. 12:00, minute par minute
        TimelinePointDto point = lastHour.timeline().stream()
                .filter(p -> p.start().equals(Instant.parse("2026-12-20T11:30:00Z"))).findFirst().orElseThrow();
        assertThat(point.count()).isEqualTo(2);
        assertThat(point.creditTotal()).isEqualByComparingTo("100");
        assertThat(point.debitTotal()).isEqualByComparingTo("40");

        assertThat(service.summary(null, null).bucket()).isEqualTo("PT1H");
        assertThat(service.summary(null, null).timeline()).hasSize(25);
        SummaryDto week = service.summary(NOW.minus(Duration.ofDays(7)), NOW);
        assertThat(week.bucket()).isEqualTo("PT24H");
        assertThat(week.timeline().stream().mapToLong(TimelinePointDto::count).sum()).isEqualTo(2);
    }

    @Test
    void accountWindowsListOnlyThatAccount() {
        Instant t = NOW.minusSeconds(600);
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 100, t));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 30, t.plusSeconds(120)));
        input.pipeInput("A2", json("A2", "CREDIT", "DEPOSIT", 999, t));

        AccountWindowsDto a1 = service.account("A1", null, null);

        assertThat(a1.windows()).hasSize(2);
        assertThat(a1.totals().count()).isEqualTo(2);
        assertThat(a1.totals().credit().total()).isEqualByComparingTo("100");
        assertThat(a1.windows().get(0).end()).isEqualTo(a1.windows().get(0).start().plus(Duration.ofMinutes(1)));
        assertThat(service.account("INCONNU", null, null).windows()).isEmpty();
    }

    @Test
    void invalidPeriodsAreRejected() {
        assertThatThrownBy(() -> service.summary(NOW, NOW.minusSeconds(1))).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("anterieur");
        assertThatThrownBy(() -> service.summary(NOW.minus(Duration.ofDays(8)), NOW)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("7 jours");
    }

    @Test
    void emptyStoreGivesZeroIndicators() {
        SummaryDto s = service.summary(null, null);
        assertThat(s.totals().count()).isZero();
        assertThat(s.topAccounts()).isEmpty();
        assertThat(s.net()).isEqualByComparingTo("0");
    }
}
