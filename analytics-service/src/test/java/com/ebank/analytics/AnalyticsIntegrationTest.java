package com.ebank.analytics;

import com.ebank.analytics.query.AnalyticsDtos.SummaryDto;
import com.ebank.analytics.query.AnalyticsQueryService;
import com.ebank.analytics.query.AnalyticsUnavailableException;
import com.ebank.analytics.streams.LiveOperation;
import com.ebank.analytics.web.LiveOperationsHub;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.ebank.analytics.streams.TestEvents.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chaine reelle avec un broker Kafka embarque : message JSON publie dans ebank.operations -> Kafka Streams ->
 * store interrogeable par l'API -> notification temps reel.
 */
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.streams.state-dir=${java.io.tmpdir}/analytics-it-${random.uuid}",
        "spring.kafka.streams.properties.commit.interval.ms=100",
        "spring.cloud.config.enabled=false",
        "spring.cloud.discovery.enabled=false",
        "eureka.client.enabled=false"
})
@EmbeddedKafka(partitions = 1, topics = "ebank.operations")
class AnalyticsIntegrationTest {

    @Autowired
    AnalyticsQueryService queries;
    @Autowired
    LiveOperationsHub hub;
    @Autowired
    EmbeddedKafkaBroker broker;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Test
    void publishedOperationsReachTheIndicatorsAndTheLiveStream() throws Exception {
        List<LiveOperation> live = new CopyOnWriteArrayList<>();
        hub.addListener(live::add);
        KafkaTemplate<String, String> producer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                KafkaTestUtils.producerProps(broker), new StringSerializer(), new StringSerializer()));

        Instant now = Instant.now();
        producer.send("ebank.operations", "ACC-1", json("ACC-1", "CREDIT", "DEPOSIT", 1500, now)).get();
        producer.send("ebank.operations", "ACC-1", json("ACC-1", "DEBIT", "WITHDRAWAL", 400, now)).get();
        producer.send("ebank.operations", "ACC-2", json("ACC-2", "CREDIT", "DEPOSIT", 60, now)).get();

        SummaryDto summary = waitForCount(3);
        assertThat(summary.totals().credit().total()).isEqualByComparingTo("1560");
        assertThat(summary.totals().debit().total()).isEqualByComparingTo("400");
        assertThat(summary.activeAccounts()).isEqualTo(2);
        assertThat(queries.account("ACC-1", null, null).totals().count()).isEqualTo(2);
        assertThat(live).hasSize(3);
        assertThat(live.get(0).accountId()).isEqualTo("ACC-1");
        producer.destroy();
    }

    private SummaryDto waitForCount(long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 60_000;
        SummaryDto last = null;
        while (System.currentTimeMillis() < deadline) {
            try {
                last = queries.summary(null, null);
                if (last.totals().count() >= expected) {
                    return last;
                }
            } catch (AnalyticsUnavailableException e) {
                // flux en cours de demarrage
            }
            Thread.sleep(250);
        }
        throw new AssertionError("Indicateurs non mis a jour : " + last);
    }
}
