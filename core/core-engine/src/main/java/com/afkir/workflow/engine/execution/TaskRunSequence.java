package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.TaskRun;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hands out the sequence numbers of one Execution's Task runs, continuing after the rows
 * already saved. Thread-safe: the {@link ExecutionPlanner} numbers the Task runs it starts
 * on the runner thread, while workers number the retry Attempts and Child task runs they
 * still write themselves.
 */
public final class TaskRunSequence {

    private final AtomicInteger last;

    private TaskRunSequence(int last) {
        this.last = new AtomicInteger(last);
    }

    public static TaskRunSequence after(List<TaskRun> existing) {
        return new TaskRunSequence(existing.stream().mapToInt(TaskRun::sequence).max().orElse(0));
    }

    public int next() {
        return last.incrementAndGet();
    }
}
