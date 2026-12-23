package io.flowforge.controlplane.api;

import io.flowforge.controlplane.api.dto.SubmitWorkflowRequest;
import io.flowforge.controlplane.api.dto.WorkflowDetailResponse;
import io.flowforge.controlplane.config.CorrelationIdFilter;
import io.flowforge.controlplane.service.WorkflowService;
import io.flowforge.domain.model.Workflow;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for submitting and inspecting workflow DAGs.
 */
@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {
    private final WorkflowService workflowService;

    public WorkflowController(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WorkflowDetailResponse submit(
            @Valid @RequestBody SubmitWorkflowRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = CorrelationIdFilter.HEADER, required = false) String correlationId
    ) {
        return workflowService.submit(request, idempotencyKey, correlationId);
    }

    @GetMapping
    public List<Workflow> list(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String tenantId
    ) {
        return workflowService.listRecent(limit, tenantId);
    }

    @GetMapping("/{workflowId}")
    public WorkflowDetailResponse getDetail(@PathVariable UUID workflowId) {
        return workflowService.getDetail(workflowId);
    }
}
