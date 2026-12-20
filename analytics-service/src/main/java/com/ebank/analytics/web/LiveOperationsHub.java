package com.ebank.analytics.web;

import com.ebank.analytics.config.AnalyticsProperties;
import com.ebank.analytics.streams.LiveOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Diffusion SSE : chaque operation traitee par Kafka Streams est poussee aux tableaux de bord connectes
 * (evenement "operation"). Un commentaire de maintien est envoye toutes les 20 s, ce qui detecte et retire les
 * connexions fermees.
 */
@Component
public class LiveOperationsHub {

    private static final Logger log = LoggerFactory.getLogger(LiveOperationsHub.class);

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final List<Consumer<LiveOperation>> listeners = new CopyOnWriteArrayList<>();
    private final AnalyticsProperties props;

    public LiveOperationsHub(AnalyticsProperties props) {
        this.props = props;
    }

    public SseEmitter subscribe() {
        if (emitters.size() >= props.maxSseClients()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Trop de connexions temps reel ouvertes");
        }
        SseEmitter emitter = new SseEmitter(props.sseTimeout().toMillis());
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        emitters.add(emitter);
        send(emitter, SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON).reconnectTime(3000));
        return emitter;
    }

    /** Appele par le thread Kafka Streams apres la mise a jour du store. */
    public void publish(LiveOperation operation) {
        listeners.forEach(l -> l.accept(operation));
        for (SseEmitter emitter : emitters) {
            send(emitter, SseEmitter.event().name("operation").id(operation.eventId())
                    .data(operation, MediaType.APPLICATION_JSON));
        }
    }

    @Scheduled(fixedRate = 20_000)
    void keepAlive() {
        for (SseEmitter emitter : emitters) {
            send(emitter, SseEmitter.event().comment("keep-alive"));
        }
    }

    /** Ecoute interne (tests d'integration, journalisation). */
    public void addListener(Consumer<LiveOperation> listener) {
        listeners.add(listener);
    }

    public int connections() {
        return emitters.size();
    }

    private void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            emitters.remove(emitter);
            emitter.completeWithError(e);
            log.debug("Connexion SSE fermee : {}", e.getMessage());
        }
    }
}
