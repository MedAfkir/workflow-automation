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
import java.util.function.Predicate;

final class InMemoryTaskRunRepository implements TaskRunRepository {

    private final Map<UUID, TaskRun> store = new LinkedHashMap<>();
    private Predicate<TaskRun> stopWorkerOn;
    private volatile Hold hold;

    private record Hold(String taskId, TaskRunState state, CountDownLatch onHold, CountDownLatch until) {
        boolean matches(TaskRun taskRun) {
            return taskRun.taskId().value().equals(taskId) && taskRun.state() == state;
        }
    }

    static final class WorkerStopped extends RuntimeException {
        WorkerStopped(TaskRun taskRun) {
            super("Worker stopped before it saved the Task run of " + taskRun.taskId().value() + " " + taskRun.state());
        }
    }

    /**
     * Makes the next save that ends the Task run of {@code taskId} throw {@link WorkerStopped}
     * instead, so that the Task run stays RUNNING as a worker that stops leaves it.
     */
    synchronized void stopWorkerOnEnding(String taskId) {
        stopWorkerOn = taskRun -> taskRun.taskId().value().equals(taskId) && taskRun.state() != TaskRunState.RUNNING;
    }

    /**
     * Makes the next save of a Task run of {@code taskId} in {@code state} throw
     * {@link WorkerStopped} instead, as a worker that stops before it saved it.
     */
    synchronized void stopWorkerOnSaving(String taskId, TaskRunState state) {
        stopWorkerOn = taskRun -> taskRun.taskId().value().equals(taskId) && taskRun.state() == state;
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

    // As on the database, a save that fails undoes those before it. Not synchronized as a whole,
    // so that a held save still lets other threads read meanwhile.
    @Override
    public List<TaskRun> saveAll(List<TaskRun> taskRuns) {
        var before = snapshot();
        try {
            return taskRuns.stream().map(this::save).toList();
        } catch (RuntimeException e) {
            restore(before);
            throw e;
        }
    }

    private synchronized Map<UUID, TaskRun> snapshot() {
        return new LinkedHashMap<>(store);
    }

    private synchronized void restore(Map<UUID, TaskRun> snapshot) {
        store.clear();
        store.putAll(snapshot);
    }

    private synchronized TaskRun store(TaskRun taskRun) {
        if (stopWorkerOn != null && stopWorkerOn.test(taskRun)) {
            stopWorkerOn = null;
            throw new WorkerStopped(taskRun);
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
