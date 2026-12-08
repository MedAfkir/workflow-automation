package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.execution.TaskRunState;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class InMemoryTaskRunRepository implements TaskRunRepository {

    private final Map<UUID, TaskRun> store = new LinkedHashMap<>();
    private String stopWorkerOnEnding;

    static final class WorkerStopped extends RuntimeException {
        WorkerStopped(String taskId) {
            super("Worker stopped before it saved how the Task run of " + taskId + " ended");
        }
    }

    /**
     * Makes the next save that ends the Task run of {@code taskId} throw {@link WorkerStopped}
     * instead, so that the Task run stays RUNNING as a worker that stops leaves it.
     */
    synchronized void stopWorkerOnEnding(String taskId) {
        stopWorkerOnEnding = taskId;
    }

    @Override
    public synchronized TaskRun save(TaskRun taskRun) {
        if (taskRun.taskId().value().equals(stopWorkerOnEnding) && taskRun.state() != TaskRunState.RUNNING) {
            stopWorkerOnEnding = null;
            throw new WorkerStopped(taskRun.taskId().value());
        }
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
