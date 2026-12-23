package io.flowforge.controlplane.event;

import io.flowforge.domain.event.DomainEventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Real-time Server-Sent Events hub broadcasting lifecycle events to connected operational console clients.
 */
@Component
public class EventStreamHub {
    private static final Logger log = LoggerFactory.getLogger(EventStreamHub.class);
    private static final int RING_BUFFER_SIZE = 60;
    private static final long EMITTER_TIMEOUT_MS = 10L * 60L * 1000L;

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final Deque<DomainEventEnvelope> recentEvents = new ArrayDeque<>(RING_BUFFER_SIZE);

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(ex -> emitters.remove(emitter));

        try {
            emitter.send(SseEmitter.event().name("connected").data("FlowForge event stream active"));
        } catch (IOException ex) {
            emitters.remove(emitter);
        }
        return emitter;
    }

    public void publish(
            String eventType,
            String aggregateType,
            String aggregateId,
            String correlationId,
            Long fencingToken,
            String payloadJson
    ) {
        DomainEventEnvelope envelope = new DomainEventEnvelope(
                UUID.randomUUID(),
                eventType,
                DomainEventEnvelope.CURRENT_SCHEMA_VERSION,
                aggregateType,
                aggregateId,
                correlationId,
                fencingToken,
                Instant.now(),
                payloadJson
        );
        synchronized (recentEvents) {
            if (recentEvents.size() >= RING_BUFFER_SIZE) {
                recentEvents.pollFirst();
            }
            recentEvents.addLast(envelope);
        }

        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().id(envelope.eventId().toString()).name(eventType).data(envelope));
            } catch (IOException ex) {
                log.debug("Removing disconnected SSE client: {}", ex.getMessage());
                emitters.remove(emitter);
            }
        }
    }

    public List<DomainEventEnvelope> recentEvents() {
        synchronized (recentEvents) {
            return List.copyOf(recentEvents);
        }
    }
}
