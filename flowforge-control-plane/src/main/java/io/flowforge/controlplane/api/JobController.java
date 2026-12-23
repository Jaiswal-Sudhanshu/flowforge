package io.flowforge.controlplane.api;

import io.flowforge.controlplane.api.dto.JobDetailResponse;
import io.flowforge.controlplane.api.dto.ProtocolRequests;
import io.flowforge.controlplane.service.JobExecutionService;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobStatus;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for inspecting jobs and handling fenced worker execution callbacks.
 */
@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {
    private final JobExecutionService jobExecutionService;

    public JobController(JobExecutionService jobExecutionService) {
        this.jobExecutionService = jobExecutionService;
    }

    @GetMapping
    public List<Job> list(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) JobStatus status,
            @RequestParam(required = false) String queueName
    ) {
        return jobExecutionService.listRecent(limit, status, queueName);
    }

    @GetMapping("/{jobId}")
    public JobDetailResponse detail(@PathVariable UUID jobId) {
        return jobExecutionService.getDetail(jobId);
    }

    @PostMapping("/{jobId}/claim")
    public Job claim(@PathVariable UUID jobId, @Valid @RequestBody ProtocolRequests.ClaimJobRequest request) {
        return jobExecutionService.claim(jobId, request);
    }

    @PostMapping("/{jobId}/lease/renew")
    public void renewLease(@PathVariable UUID jobId, @Valid @RequestBody ProtocolRequests.ClaimJobRequest request) {
        jobExecutionService.renewLease(jobId, request.workerId(), request.fencingToken());
    }

    @PostMapping("/{jobId}/complete")
    public Job complete(@PathVariable UUID jobId, @Valid @RequestBody ProtocolRequests.CompleteJobRequest request) {
        return jobExecutionService.complete(jobId, request);
    }

    @PostMapping("/{jobId}/fail")
    public Job fail(@PathVariable UUID jobId, @Valid @RequestBody ProtocolRequests.FailJobRequest request) {
        return jobExecutionService.fail(jobId, request);
    }

    @PostMapping("/{jobId}/cancel")
    public Job cancel(@PathVariable UUID jobId, @RequestParam(required = false) String actor) {
        return jobExecutionService.cancel(jobId, actor);
    }
}
