package io.flowforge.domain.policy;

import io.flowforge.domain.exception.InvalidWorkflowDagException;
import io.flowforge.domain.model.JobSpec;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates workflow job specifications for acyclicity, unique keys, and valid dependency references
 * using Kahn's topological sort algorithm.
 */
public final class WorkflowDagValidator {
    private WorkflowDagValidator() {
    }

    public static List<JobSpec> validateAndSort(List<JobSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            throw new InvalidWorkflowDagException("Workflow must contain at least one job");
        }

        Map<String, JobSpec> byKey = new HashMap<>();
        for (JobSpec spec : specs) {
            if (byKey.putIfAbsent(spec.key(), spec) != null) {
                throw new InvalidWorkflowDagException("Duplicate job key in workflow: " + spec.key());
            }
        }

        Map<String, Integer> inDegree = new HashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        for (JobSpec spec : specs) {
            inDegree.put(spec.key(), 0);
            dependents.put(spec.key(), new ArrayList<>());
        }

        for (JobSpec spec : specs) {
            Set<String> seenDeps = new HashSet<>();
            for (String dep : spec.dependsOnKeys()) {
                if (dep.equals(spec.key())) {
                    throw new InvalidWorkflowDagException("Job cannot depend on itself: " + spec.key());
                }
                if (!byKey.containsKey(dep)) {
                    throw new InvalidWorkflowDagException(
                            "Job '%s' references unknown dependency '%s'".formatted(spec.key(), dep)
                    );
                }
                if (seenDeps.add(dep)) {
                    dependents.get(dep).add(spec.key());
                    inDegree.compute(spec.key(), (k, v) -> v + 1);
                }
            }
        }

        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }

        List<JobSpec> sorted = new ArrayList<>(specs.size());
        while (!queue.isEmpty()) {
            String key = queue.poll();
            sorted.add(byKey.get(key));
            for (String next : dependents.get(key)) {
                int remaining = inDegree.compute(next, (k, v) -> v - 1);
                if (remaining == 0) {
                    queue.add(next);
                }
            }
        }

        if (sorted.size() != specs.size()) {
            throw new InvalidWorkflowDagException("Workflow DAG contains a dependency cycle");
        }

        return List.copyOf(sorted);
    }
}
