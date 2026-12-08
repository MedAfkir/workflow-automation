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
import java.util.concurrent.CountDownLatch;

final class InMemoryTaskRunRepository implements TaskRunRepository {

    private final Map<UUID, TaskRun> store = new LinkedHashMap<>();
    private String stopWorkerOnEnding;
    private volatile Hold hold;

    private record Hold(String taskId, TaskRunState state, CountDownLatch onHold, CountDownLatch until) {
        boolean matches(TaskRun taskRun) {
            return taskRun.taskId().value().equals(taskId) && taskRun.state() == state;
        }
    }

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

    /**
     * Makes the next save of the Task run of {@code taskId} in {@code state} count {@code onHold}
     * down and then wait until {@code until} opens, so that the runner is held at that save.
     */
    void holdSave(String taskId, TaskRunState state, CountDownLatch onHold, CountDownLatch until) {
        hold = new Hold(taskId, state, onHold, until);
    }

    @Override
    public TaskRun save(TaskRun taskRun) {
        // As on the database: the engine runs on virtual threads, whose sockets close on interrupt.
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Closed by interrupt: cannot save the Task run of " + taskRun.taskId().value());
        }
        var held = hold;
        if (held != null && held.matches(taskRun)) {
            hold = null;
            held.onHold().countDown();
            // Waits outside the lock, so that other threads can still save and read Task runs meanwhile.
            try {
                held.until().await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while holding the save of " + held.taskId(), e);
            }
        }
        return store(taskRun);
    }

    private synchronized TaskRun store(TaskRun taskRun) {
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

    List<TaskRun> childRuns() {
        return all().stream()
                .filter(taskRun -> !taskRun.isRoot())
                .sorted(Comparator.comparingInt(TaskRun::sequence))
                .toList();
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
