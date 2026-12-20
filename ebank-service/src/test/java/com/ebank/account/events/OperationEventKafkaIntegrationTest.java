package com.ebank.account.events;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.entities.BankAccount;
import com.ebank.account.repositories.BankAccountRepository;
import com.ebank.account.services.BankAccountService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration reelle avec un broker Kafka embarque : une operation validee produit un message JSON
 * (cle = accountId) dans ebank.operations ; une operation annulee (rollback) n'en produit aucun.
 */
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.cloud.config.enabled=false",
        "spring.cloud.discovery.enabled=false",
        "eureka.client.enabled=false",
        "spring.ai.mcp.server.enabled=false",
        "spring.jpa.show-sql=false"
})
@EmbeddedKafka(partitions = 1, topics = "ebank.operations")
class OperationEventKafkaIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    BankAccountService service;
    @Autowired
    BankAccountRepository accounts;
    @Autowired
    EmbeddedKafkaBroker broker;
    @MockitoBean
    CustomerRestClient customers;

    private Consumer<String, String> consumer;

    @BeforeEach
    void subscribe() {
        Map<String, Object> props = KafkaTestUtils.consumerProps("it-" + System.nanoTime(), "true", broker);
        props.put("auto.offset.reset", "latest");
        consumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer()).createConsumer();
        broker.consumeFromAnEmbeddedTopic(consumer, "ebank.operations");
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void committedOperationsArePublishedAndRolledBackOnesAreNot() throws Exception {
        List<BankAccount> all = accounts.findAll();
        String source = all.get(0).getId();
        String target = all.get(1).getId();

        service.credit(source, 500, "Depot");
        // virement vers un compte inconnu : le debit est annule (rollback), aucun evenement ne doit partir
        assertThatThrownBy(() -> service.transfer(source, "inconnu", 100)).isInstanceOf(ResponseStatusException.class);
        service.transfer(source, target, 200);

        List<ConsumerRecord<String, String>> records = poll(3);
        assertThat(records).hasSize(3);

        JsonNode deposit = JSON.readTree(records.get(0).value());
        assertThat(records.get(0).key()).isEqualTo(source);
        assertThat(deposit.get("accountId").asText()).isEqualTo(source);
        assertThat(deposit.get("type").asText()).isEqualTo("CREDIT");
        assertThat(deposit.get("category").asText()).isEqualTo("DEPOSIT");
        assertThat(deposit.get("amount").asDouble()).isEqualTo(500);
        assertThat(deposit.get("operationDate").asText()).matches("\\d{4}-\\d{2}-\\d{2}T.*Z");

        JsonNode debitLeg = JSON.readTree(records.get(1).value());
        JsonNode creditLeg = JSON.readTree(records.get(2).value());
        assertThat(debitLeg.get("type").asText()).isEqualTo("DEBIT");
        assertThat(debitLeg.get("amount").asDouble()).isEqualTo(200);
        assertThat(creditLeg.get("accountId").asText()).isEqualTo(target);
        assertThat(debitLeg.get("category").asText()).isEqualTo("TRANSFER");
        assertThat(debitLeg.get("transferId").asText()).isEqualTo(creditLeg.get("transferId").asText());

        assertThat(poll(1)).as("aucun evenement pour le virement annule").isEmpty();
    }

    private List<ConsumerRecord<String, String>> poll(int expected) {
        List<ConsumerRecord<String, String>> out = new ArrayList<>();
        long deadline = System.currentTimeMillis() + (expected == 1 ? 3000 : 20000);
        while (out.size() < expected && System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(500));
            batch.forEach(out::add);
        }
        return out;
    }
}
