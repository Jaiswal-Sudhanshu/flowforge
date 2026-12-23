package io.flowforge.worker.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Priority-ordered Kafka dispatch listener with manual acknowledgment.
 */
@Component
@ConditionalOnProperty(name = "flowforge.worker.kafka-enabled", havingValue = "true", matchIfMissing = true)
public class JobDispatchListener {
    private static final Logger log = LoggerFactory.getLogger(JobDispatchListener.class);

    private final WorkerRuntimeService runtimeService;
    private final ObjectMapper objectMapper;

    public JobDispatchListener(WorkerRuntimeService runtimeService, ObjectMapper objectMapper) {
        this.runtimeService = runtimeService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = {
            "flowforge.jobs.critical",
            "flowforge.jobs.high",
            "flowforge.jobs.normal",
            "flowforge.jobs.low"
    })
    public void onDispatch(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            JsonNode envelope = objectMapper.readTree(record.value());
            String payloadRaw = envelope.path("payloadJson").asText("{}");
            JsonNode payload = objectMapper.readTree(payloadRaw);

            UUID jobId = UUID.fromString(payload.path("jobId").asText());
            String jobType = payload.path("jobType").asText();
            String queueName = payload.path("queueName").asText("default");
            long fencingToken = payload.path("fencingToken").asLong();
            long timeoutMs = payload.path("timeoutMs").asLong(60_000L);

            if (runtimeService.canAccept(jobType, queueName)) {
                runtimeService.processDispatch(jobId, fencingToken, timeoutMs);
            } else {
                log.debug("Skipping incompatible/saturated dispatch job={} type={} queue={}", jobId, jobType, queueName);
            }
            ack.acknowledge();
        } catch (Exception ex) {
            log.warn("Failed to process Kafka dispatch record offset={}: {}", record.offset(), ex.getMessage());
            ack.acknowledge();
        }
    }
}
