package io.flowforge.controlplane.service;

import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.event.DomainEventEnvelope;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EventStreamHubTest {

    @Test
    void retainsRecentEventsInBoundedRingBuffer() {
        EventStreamHub hub = new EventStreamHub();
        for (int i = 0; i < 75; i++) {
            hub.publish("JobDispatched", "JOB", "job-" + i, "corr-" + i, (long) i, "{}");
        }
        List<DomainEventEnvelope> events = hub.recentEvents();
        assertThat(events).hasSize(60);
        assertThat(events.getFirst().aggregateId()).isEqualTo("job-15");
        assertThat(events.getLast().aggregateId()).isEqualTo("job-74");
    }
}
