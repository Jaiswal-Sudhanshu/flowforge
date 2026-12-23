package io.flowforge.controlplane.api;

import io.flowforge.controlplane.api.dto.ProtocolRequests;
import io.flowforge.controlplane.service.ClusterService;
import io.flowforge.domain.model.WorkerNode;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST endpoints for worker node registration, heartbeats, draining, and fleet listing.
 */
@RestController
@RequestMapping("/api/v1/workers")
public class WorkerController {
    private final ClusterService clusterService;

    public WorkerController(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    @GetMapping
    public List<WorkerNode> list() {
        return clusterService.listWorkers();
    }

    @PostMapping("/register")
    public WorkerNode register(@Valid @RequestBody ProtocolRequests.WorkerRegisterRequest request) {
        return clusterService.register(request);
    }

    @PostMapping("/{workerId}/heartbeat")
    public WorkerNode heartbeat(
            @PathVariable String workerId,
            @Valid @RequestBody ProtocolRequests.WorkerHeartbeatRequest request
    ) {
        return clusterService.heartbeat(workerId, request);
    }

    @PostMapping("/{workerId}/drain")
    public WorkerNode drain(@PathVariable String workerId) {
        return clusterService.markDraining(workerId);
    }
}
