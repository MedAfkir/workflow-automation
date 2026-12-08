package com.afkir.workflow.domain.execution;

import java.util.Set;

/**
 * What to list among every Execution. An empty set or a null or blank fragment does not filter.
 * The Workflow key, namespace and Execution id fragments match anywhere in their field, ignoring
 * case, and {@code text} matches any of those three fields. The trigger type matches exactly,
 * ignoring case. Criteria combine with AND; states combine with OR.
 *
 * @param limit the most Executions to return, at least 1
 */
public record ExecutionSearch(
        Set<ExecutionState> states,
        String workflowKey,
        String namespace,
        String triggerType,
        String executionId,
        String text,
        int limit) {

    public ExecutionSearch {
        states = states == null ? Set.of() : Set.copyOf(states);
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1, got " + limit);
        }
    }
}
