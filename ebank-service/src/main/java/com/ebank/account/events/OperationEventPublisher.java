package com.ebank.account.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Publie l'evenement dans Kafka une fois la transaction VALIDEE (AFTER_COMMIT) : une operation annulee
 * (solde insuffisant, erreur) ne produit aucun evenement. L'envoi est asynchrone : si Kafka est arrete,
 * l'operation bancaire reussit quand meme et l'echec est seulement journalise.
 */
@Component
@ConditionalOnProperty(name = "ebank.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OperationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OperationEventPublisher.class);

    private final KafkaTemplate<String, OperationEvent> kafka;
    private final String topic;

    public OperationEventPublisher(KafkaTemplate<String, OperationEvent> kafka,
                                   @Value("${ebank.kafka.operations-topic:ebank.operations}") String topic) {
        this.kafka = kafka;
        this.topic = topic;
    }

    @Async("operationEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOperationRecorded(OperationEvent event) {
        try {
            kafka.send(topic, event.accountId(), event).whenComplete((result, error) -> {
                if (error != null) {
                    log.warn("OperationEvent {} non publie dans {} : {}", event.eventId(), topic, error.getMessage());
                } else {
                    log.debug("OperationEvent {} publie ({}-{})", event.eventId(),
                            result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                }
            });
        } catch (RuntimeException e) {
            log.warn("OperationEvent {} non publie dans {} : {}", event.eventId(), topic, e.getMessage());
        }
    }
}
