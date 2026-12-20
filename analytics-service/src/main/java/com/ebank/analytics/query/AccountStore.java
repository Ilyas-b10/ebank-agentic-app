package com.ebank.analytics.query;

import com.ebank.analytics.streams.OperationStats;
import org.apache.kafka.streams.state.ReadOnlyWindowStore;

/** Acces au store fenetre par compte (Kafka Streams en production, TopologyTestDriver en test). */
@FunctionalInterface
public interface AccountStore {

    /** @throws AnalyticsUnavailableException si le flux n'est pas pret (demarrage, Kafka arrete, reequilibrage) */
    ReadOnlyWindowStore<String, OperationStats> get();
}
