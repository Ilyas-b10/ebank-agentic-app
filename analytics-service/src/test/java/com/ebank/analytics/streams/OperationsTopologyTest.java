package com.ebank.analytics.streams;

import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.apache.kafka.streams.state.WindowStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static com.ebank.analytics.streams.TestEvents.PROPS;
import static com.ebank.analytics.streams.TestEvents.json;
import static org.assertj.core.api.Assertions.assertThat;

/** Topologie Kafka Streams testee sans broker (TopologyTestDriver). */
class OperationsTopologyTest {

    private static final Instant T0 = Instant.parse("2026-12-20T10:00:05Z");

    private TopologyTestDriver driver;
    private TestInputTopic<String, String> input;
    private WindowStore<String, OperationStats> store;
    private final List<LiveOperation> notified = new ArrayList<>();
    private final List<Long> countSeenByListener = new ArrayList<>();

    @BeforeEach
    void setUp() {
        StreamsBuilder builder = new StreamsBuilder();
        OperationsTopology.build(builder, PROPS, op -> {
            notified.add(op);
            // le store doit deja contenir l'operation quand la notification part
            OperationStats s = store.fetch(op.accountId(), windowStart(op.operationDate()));
            countSeenByListener.add(s == null ? 0 : s.count());
        });
        Properties config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, "test");
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        config.put(StreamsConfig.DEFAULT_DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        driver = new TopologyTestDriver(builder.build(), config);
        input = driver.createInputTopic("ebank.operations", new StringSerializer(), new StringSerializer());
        store = driver.getWindowStore(OperationsTopology.ACCOUNT_STORE);
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    @Test
    void aggregatesCountAndDebitCreditTotalsPerAccountAndWindow() {
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 1000, T0));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 250.5, T0.plusSeconds(20)));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 100, T0.plusSeconds(70)));   // fenetre suivante
        input.pipeInput("A2", json("A2", "CREDIT", "DEPOSIT", 40, T0.plusSeconds(10)));

        OperationStats first = store.fetch("A1", windowStart(T0));
        assertThat(first.count()).isEqualTo(2);
        assertThat(first.credit().total()).isEqualByComparingTo("1000");
        assertThat(first.debit().total()).isEqualByComparingTo("250.50");
        assertThat(first.deposits().count()).isEqualTo(1);
        assertThat(first.withdrawals().count()).isEqualTo(1);

        OperationStats second = store.fetch("A1", windowStart(T0.plusSeconds(70)));
        assertThat(second.count()).isEqualTo(1);
        assertThat(second.debit().total()).isEqualByComparingTo("100");

        assertThat(store.fetch("A2", windowStart(T0)).credit().total()).isEqualByComparingTo("40");
    }

    @Test
    void transferLegsAreCountedOutOnTheSourceAndInOnTheTarget() {
        input.pipeInput("A1", json("e1", "A1", "DEBIT", "TRANSFER", 300, T0, "t-1"));
        input.pipeInput("A2", json("e2", "A2", "CREDIT", "TRANSFER", 300, T0, "t-1"));

        OperationStats source = store.fetch("A1", windowStart(T0));
        OperationStats target = store.fetch("A2", windowStart(T0));
        assertThat(source.transfersOut().count()).isEqualTo(1);
        assertThat(source.transfersIn().count()).isZero();
        assertThat(target.transfersIn().total()).isEqualByComparingTo("300");
        assertThat(target.credit().total()).isEqualByComparingTo("300");
    }

    @Test
    void eventTimeDecidesTheWindowNotTheArrivalTime() {
        Instant earlier = T0.minusSeconds(3600);
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 10, T0));
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 20, earlier));   // en retard, mais dans la grace

        assertThat(store.fetch("A1", windowStart(earlier)).credit().total()).isEqualByComparingTo("20");
        assertThat(store.fetch("A1", windowStart(T0)).credit().total()).isEqualByComparingTo("10");
    }

    @Test
    void invalidOrUnreadableEventsAreSkippedWithoutStoppingTheStream() {
        input.pipeInput("A1", "{pas du json");
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 0, T0));            // montant nul
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", -5, T0));           // montant negatif
        input.pipeInput("AUTRE", json("A1", "CREDIT", "DEPOSIT", 5, T0));         // cle differente du compte
        input.pipeInput("A1", json("A1", "INCONNU", "DEPOSIT", 5, T0));           // type inconnu
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 7, T0));            // seul evenement valide

        OperationStats s = store.fetch("A1", windowStart(T0));
        assertThat(s.count()).isEqualTo(1);
        assertThat(s.credit().total()).isEqualByComparingTo("7");
        assertThat(store.fetch("AUTRE", windowStart(T0))).isNull();
        assertThat(notified).hasSize(1);
    }

    @Test
    void notificationIsSentAfterTheStoreUpdate() {
        input.pipeInput("A1", json("A1", "CREDIT", "DEPOSIT", 10, T0));
        input.pipeInput("A1", json("A1", "DEBIT", "WITHDRAWAL", 5, T0.plusSeconds(1)));

        assertThat(notified).extracting(LiveOperation::type).containsExactly(OperationType.CREDIT, OperationType.DEBIT);
        assertThat(notified.get(1).amount()).isEqualTo(5);
        assertThat(countSeenByListener).containsExactly(1L, 2L);
    }

    private static long windowStart(Instant t) {
        long size = PROPS.windowSize().toMillis();
        return t.toEpochMilli() / size * size;
    }
}
