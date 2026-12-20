package com.ebank.analytics.streams;

import com.ebank.analytics.config.AnalyticsProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.state.WindowStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.serializer.JsonSerde;

import java.util.function.Consumer;

/**
 * Topologie Kafka Streams :
 * <pre>
 * ebank.operations (cle accountId) --filtre--> agregat fenetre par compte (store operations-by-account)
 *                                           \-> notification temps reel (SSE), apres la mise a jour du store
 * </pre>
 * Le detail par categorie est porte par l'agregat de chaque compte : aucune repartition, et le store est a jour
 * au moment ou la notification part (le tableau de bord relit alors des chiffres coherents).
 */
public final class OperationsTopology {

    public static final String ACCOUNT_STORE = "operations-by-account";

    private static final Logger log = LoggerFactory.getLogger(OperationsTopology.class);

    private OperationsTopology() {
    }

    public static KStream<String, OperationEvent> build(StreamsBuilder builder, AnalyticsProperties props,
                                                        Consumer<LiveOperation> listener) {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        JsonSerde<OperationEvent> eventSerde = new JsonSerde<>(OperationEvent.class, mapper).ignoreTypeHeaders().noTypeInfo();
        JsonSerde<OperationStats> statsSerde = new JsonSerde<>(OperationStats.class, mapper).ignoreTypeHeaders().noTypeInfo();

        KStream<String, OperationEvent> operations = builder
                .stream(props.operationsTopic(), Consumed.with(Serdes.String(), eventSerde)
                        .withTimestampExtractor(new OperationTimestampExtractor()))
                .filter((accountId, event) -> {
                    boolean valid = event != null && event.isValid(accountId);
                    if (!valid) {
                        log.warn("OperationEvent ignore (invalide ou cle differente du compte) : cle={} valeur={}", accountId, event);
                    }
                    return valid;
                });

        operations
                .groupByKey(Grouped.with(Serdes.String(), eventSerde))
                .windowedBy(TimeWindows.ofSizeAndGrace(props.windowSize(), props.grace()))
                .aggregate(() -> OperationStats.EMPTY, (accountId, event, stats) -> stats.plus(event),
                        Materialized.<String, OperationStats, WindowStore<Bytes, byte[]>>as(ACCOUNT_STORE)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(statsSerde)
                                .withRetention(props.retention().plus(props.windowSize())));

        // ajoute APRES l'agregat : Kafka Streams transmet aux processeurs enfants dans l'ordre de declaration
        operations.foreach((accountId, event) -> {
            try {
                listener.accept(LiveOperation.of(event));
            } catch (RuntimeException e) {
                log.warn("Notification temps reel impossible : {}", e.getMessage());
            }
        });
        return operations;
    }
}
