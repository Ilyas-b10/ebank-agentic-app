package com.ebank.analytics.streams;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;

/** Temps d'evenement = date de l'operation (et non l'heure de reception) : chaque operation tombe dans sa fenetre. */
public class OperationTimestampExtractor implements TimestampExtractor {

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        if (record.value() instanceof OperationEvent e && e.operationDate() != null) {
            return e.operationDate().toEpochMilli();
        }
        return record.timestamp() >= 0 ? record.timestamp() : partitionTime;
    }
}
