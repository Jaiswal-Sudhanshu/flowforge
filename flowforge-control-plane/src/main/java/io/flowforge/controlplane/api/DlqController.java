package io.flowforge.controlplane.api;

import io.flowforge.controlplane.api.dto.ProtocolRequests;
import io.flowforge.controlplane.service.DlqService;
import io.flowforge.domain.model.DeadLetterRecord;
import io.flowforge.domain.model.Job;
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
 * REST endpoints for inspecting and replaying dead-lettered jobs.
 */
@RestController
@RequestMapping("/api/v1/dlq")
public class DlqController {
    private final DlqService dlqService;

    public DlqController(DlqService dlqService) {
        this.dlqService = dlqService;
    }

    @GetMapping
    public List<DeadLetterRecord> list(@RequestParam(defaultValue = "100") int limit) {
        return dlqService.listRecent(limit);
    }

    @PostMapping("/{dlqId}/replay")
    public Job replay(
            @PathVariable UUID dlqId,
            @RequestBody(required = false) ProtocolRequests.ReplayDlqRequest request
    ) {
        String actor = request == null ? "operator" : request.actor();
        return dlqService.replay(dlqId, actor);
    }
}
