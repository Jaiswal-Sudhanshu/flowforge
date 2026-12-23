package io.flowforge.worker.runtime;

import io.flowforge.domain.model.FailureClass;
import io.flowforge.domain.model.Job;
import io.flowforge.worker.config.WorkerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * HTTP protocol client communicating with the FlowForge Control Plane.
 */
@Component
public class ControlPlaneClient {
    private static final Logger log = LoggerFactory.getLogger(ControlPlaneClient.class);

    private final RestClient restClient;
    private final WorkerProperties properties;

    public ControlPlaneClient(WorkerProperties properties) {
        this.properties = properties;
        this.restClient = RestClient.builder()
                .baseUrl(properties.controlPlaneUrl())
                .build();
    }

    public boolean register() {
        try {
            Map<String, Object> body = Map.of(
                    "workerId", properties.workerId(),
                    "hostname", properties.hostname(),
                    "port", properties.port(),
                    "supportedJobTypes", properties.supportedJobTypes(),
                    "queueAffinities", properties.queueAffinities(),
                    "maxConcurrency", properties.maxConcurrency()
            );
            restClient.post()
                    .uri("/api/v1/workers/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RuntimeException ex) {
            log.warn("Control-plane registration failed for {}: {}", properties.workerId(), ex.getMessage());
            return false;
        }
    }

    public boolean heartbeat(int activeConcurrency, boolean draining) {
        try {
            restClient.post()
                    .uri("/api/v1/workers/{workerId}/heartbeat", properties.workerId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("activeConcurrency", activeConcurrency, "draining", draining))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RuntimeException ex) {
            log.debug("Heartbeat failed for {}: {}", properties.workerId(), ex.getMessage());
            return false;
        }
    }

    public Optional<Job> claim(UUID jobId, long fencingToken) {
        try {
            Job job = restClient.post()
                    .uri("/api/v1/jobs/{jobId}/claim", jobId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("workerId", properties.workerId(), "fencingToken", fencingToken))
                    .retrieve()
                    .body(Job.class);
            return Optional.ofNullable(job);
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatus.CONFLICT) {
                log.info("Fenced out or already claimed job={} token={}", jobId, fencingToken);
                return Optional.empty();
            }
            throw ex;
        }
    }

    public boolean renewLease(UUID jobId, long fencingToken) {
        try {
            restClient.post()
                    .uri("/api/v1/jobs/{jobId}/lease/renew", jobId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("workerId", properties.workerId(), "fencingToken", fencingToken))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatus.CONFLICT) {
                log.warn("Lost lease on job={} token={} (409 Conflict)", jobId, fencingToken);
                return false;
            }
            throw ex;
        }
    }

    public void complete(UUID jobId, long fencingToken, String resultJson, long durationMs) {
        try {
            restClient.post()
                    .uri("/api/v1/jobs/{jobId}/complete", jobId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "workerId", properties.workerId(),
                            "fencingToken", fencingToken,
                            "resultJson", resultJson == null ? "{}" : resultJson,
                            "durationMs", durationMs
                    ))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatus.CONFLICT) {
                log.warn("Completion fenced out for job={} token={}", jobId, fencingToken);
                return;
            }
            throw ex;
        }
    }

    public void fail(
            UUID jobId,
            long fencingToken,
            FailureClass failureClass,
            String errorCode,
            String errorMessage,
            long durationMs
    ) {
        try {
            restClient.post()
                    .uri("/api/v1/jobs/{jobId}/fail", jobId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "workerId", properties.workerId(),
                            "fencingToken", fencingToken,
                            "failureClass", failureClass.name(),
                            "errorCode", errorCode,
                            "errorMessage", errorMessage == null ? "" : errorMessage,
                            "durationMs", durationMs
                    ))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatus.CONFLICT) {
                log.warn("Failure report fenced out for job={} token={}", jobId, fencingToken);
                return;
            }
            throw ex;
        }
    }

    public List<String> supportedJobTypes() {
        return properties.supportedJobTypes();
    }
}
