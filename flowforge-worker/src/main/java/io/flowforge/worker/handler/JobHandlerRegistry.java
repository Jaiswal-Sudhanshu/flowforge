package io.flowforge.worker.handler;

import io.flowforge.domain.model.FailureClass;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Registry of pluggable job handlers plus built-in reference handlers for testing and demos.
 */
@Component
public class JobHandlerRegistry {
    private final Map<String, JobHandler> handlers;

    public JobHandlerRegistry() {
        List<JobHandler> builtIns = List.of(
                new DigestHandler(),
                new WebhookHandler(),
                new EmailHandler(),
                new FlakyChaosHandler(),
                new PoisonPillHandler()
        );
        this.handlers = builtIns.stream().collect(Collectors.toUnmodifiableMap(JobHandler::jobType, Function.identity()));
    }

    public JobHandler resolve(String jobType) {
        return handlers.get(jobType);
    }

    private static final class DigestHandler implements JobHandler {
        @Override
        public String jobType() {
            return "compute.digest";
        }

        @Override
        public JobExecutionResult execute(String jobId, String payloadJson) {
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                String hash = HexFormat.of().formatHex(sha.digest(payloadJson.getBytes(StandardCharsets.UTF_8)));
                return new JobExecutionResult.Success("{\"sha256\":\"%s\"}".formatted(hash));
            } catch (NoSuchAlgorithmException ex) {
                return new JobExecutionResult.Failure(FailureClass.TERMINAL, "ALGO_UNAVAILABLE", ex.getMessage());
            }
        }
    }

    private static final class WebhookHandler implements JobHandler {
        @Override
        public String jobType() {
            return "http.webhook";
        }

        @Override
        public JobExecutionResult execute(String jobId, String payloadJson) {
            return new JobExecutionResult.Success("{\"delivered\":true,\"statusCode\":200}");
        }
    }

    private static final class EmailHandler implements JobHandler {
        @Override
        public String jobType() {
            return "notify.email";
        }

        @Override
        public JobExecutionResult execute(String jobId, String payloadJson) {
            return new JobExecutionResult.Success("{\"queued\":true,\"jobId\":\"%s\"}".formatted(jobId));
        }
    }

    private static final class FlakyChaosHandler implements JobHandler {
        @Override
        public String jobType() {
            return "chaos.flaky";
        }

        @Override
        public JobExecutionResult execute(String jobId, String payloadJson) {
            if (payloadJson != null && payloadJson.contains("\"alwaysFail\":true")) {
                return new JobExecutionResult.Failure(
                        FailureClass.TRANSIENT,
                        "DOWNSTREAM_503",
                        "Simulated transient downstream outage"
                );
            }
            return new JobExecutionResult.Success("{\"recovered\":true}");
        }
    }

    private static final class PoisonPillHandler implements JobHandler {
        @Override
        public String jobType() {
            return "chaos.poison";
        }

        @Override
        public JobExecutionResult execute(String jobId, String payloadJson) {
            return new JobExecutionResult.Failure(
                    FailureClass.TERMINAL,
                    "INVALID_PAYLOAD_SCHEMA",
                    "Poison-pill payload failed strict schema contract"
            );
        }
    }
}
