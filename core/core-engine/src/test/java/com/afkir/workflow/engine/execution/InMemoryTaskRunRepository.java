package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class InMemoryTaskRunRepository implements TaskRunRepository {

    private final Map<UUID, TaskRun> store = new LinkedHashMap<>();

    @Override
    public synchronized TaskRun save(TaskRun taskRun) {
        store.put(taskRun.id(), taskRun);
        return taskRun;
    }

    @Override
    public synchronized List<TaskRun> findByExecutionIdOrderBySequence(ExecutionId executionId) {
        return store.values().stream()
                .filter(tr -> tr.executionId().equals(executionId))
                .sorted(Comparator.comparingInt(TaskRun::sequence))
                .toList();
    }

    synchronized List<TaskRun> all() {
        return List.copyOf(store.values());
    }

    TaskRun findRoot() {
        return all().stream().filter(TaskRun::isRoot).findFirst().orElseThrow();
    }

    List<TaskRun> byTaskId(String taskId) {
        return all().stream().filter(tr -> tr.taskId().value().equals(taskId)).toList();
    }

    TaskRun onlyRun(String taskId) {
        var runs = byTaskId(taskId);
        if (runs.size() != 1) {
            throw new AssertionError("Expected one Task run for " + taskId + " but found " + runs);
        }
        return runs.getFirst();
    }
}
