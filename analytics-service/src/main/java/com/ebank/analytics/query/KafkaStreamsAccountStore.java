package com.ebank.analytics.query;

import com.ebank.analytics.streams.OperationStats;
import com.ebank.analytics.streams.OperationsTopology;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StoreQueryParameters;
import org.apache.kafka.streams.errors.InvalidStateStoreException;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlyWindowStore;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.stereotype.Component;

/** Interactive query sur l'instance locale (une seule instance, une partition). */
@Component
public class KafkaStreamsAccountStore implements AccountStore {

    private final StreamsBuilderFactoryBean factoryBean;

    public KafkaStreamsAccountStore(StreamsBuilderFactoryBean factoryBean) {
        this.factoryBean = factoryBean;
    }

    @Override
    public ReadOnlyWindowStore<String, OperationStats> get() {
        KafkaStreams streams = factoryBean.getKafkaStreams();
        if (streams == null || streams.state() != KafkaStreams.State.RUNNING) {
            throw new AnalyticsUnavailableException("Flux Kafka Streams pas encore pret (etat "
                    + (streams == null ? "NON DEMARRE" : streams.state()) + "). Verifiez que Kafka tourne.");
        }
        try {
            return streams.store(StoreQueryParameters.fromNameAndType(OperationsTopology.ACCOUNT_STORE,
                    QueryableStoreTypes.windowStore()));
        } catch (InvalidStateStoreException e) {
            throw new AnalyticsUnavailableException("Store analytique momentanement indisponible : " + e.getMessage());
        }
    }
}
