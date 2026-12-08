package com.afkir.workflow.engine.execution;

import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.runtime.CancellationToken;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.task.TaskDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.StructuredTaskScope.Joiner;

@Component
public class StepExecutor {

    private static final Logger log = LoggerFactory.getLogger(StepExecutor.class);

    private final TaskExecutor taskExecutor;
    private final FlowableExecutor flowableExecutor;
    private final PluginRegistry registry;
    private final TaskRunRepository taskRunRepository;

    public StepExecutor(TaskExecutor taskExecutor,
                        FlowableExecutor flowableExecutor,
                        PluginRegistry registry,
                        TaskRunRepository taskRunRepository) {
        this.taskExecutor = taskExecutor;
        this.flowableExecutor = flowableExecutor;
        this.registry = registry;
        this.taskRunRepository = taskRunRepository;
    }

    /**
     * Runs one Attempt of a started Task run to its end on the calling thread and says how it
     * ended. The Task run itself is left to the planner, but this still saves the Child task
     * runs of a Flowable task, which run inside their parent's Task run, numbered from
     * {@code sequence}.
     */
    public Outcome execute(StartedTaskRun started, TaskRunSequence sequence, CancellationToken cancellation) {
        return switch (registry.require(started.task().type()).kind()) {
            case RUNNABLE -> runRunnable(started, cancellation);
            case FLOWABLE -> runFlowable(started.task(), started.context(), sequence, cancellation);
        };
    }

    private Outcome runRunnable(StartedTaskRun started, CancellationToken cancellation) {
        var task = started.task();
        var attempt = started.taskRun().latestAttemptNumber();
        var outcome = toOutcome(taskExecutor.execute(task, started.context(), cancellation));
        if (outcome instanceof Outcome.Failed failed) {
            log.warn("Task {} Attempt {} failed [{}]: {}", task.id().value(), attempt, failed.code(), failed.message());
        } else {
            log.info("Task {} Attempt {} succeeded", task.id().value(), attempt);
        }
        return outcome;
    }

    private Outcome runFlowable(TaskDefinition task,
                                ExecutionContext context,
                                TaskRunSequence sequence,
                                CancellationToken cancellation) {
        return switch (flowableExecutor.execute(task, context)) {
            case StepResult.Continue c -> new Outcome.Succeeded(c.outputs(), Map.of());
            case StepResult.Wait w -> new Outcome.WaitUntil(w.until());
            case StepResult.Fail f -> new Outcome.Failed(f.code(), f.message(), Map.of(), false);
            case StepResult.Spawn spawn -> spawn.concurrency() != null && spawn.concurrency() > 1
                    && !spawn.children().isEmpty()
                    ? runChildrenInParallel(spawn, context, sequence, cancellation)
                    : runChildrenInOrder(spawn, context, sequence, cancellation);
        };
    }

    private Outcome runChildrenInOrder(StepResult.Spawn spawn,
                                       ExecutionContext parentContext,
                                       TaskRunSequence sequence,
                                       CancellationToken cancellation) {
        for (var child : spawn.children()) {
            if (cancellation.isCancelled()) {
                return new Outcome.Failed("CANCELLED", "Execution killed", Map.of(), false);
            }
            var outcome = runChild(child, parentContext, sequence, cancellation);
            switch (outcome) {
                case Outcome.Succeeded _ -> { }
                case Outcome.Failed failed -> {
                    return new Outcome.Failed(failed.code(),
                            "Child " + child.taskDef().id().value() + " failed: " + failed.message(),
                            Map.of(), false);
                }
                case Outcome.WaitUntil _, Outcome.Crashed _ -> {
                    return outcome;
                }
            }
        }
        return new Outcome.Succeeded(Map.of("spawned", spawn.children().size()), Map.of());
    }

    private Outcome runChildrenInParallel(StepResult.Spawn spawn,
                                          ExecutionContext parentContext,
                                          TaskRunSequence sequence,
                                          CancellationToken cancellation) {
        int concurrency = spawn.concurrency();
        var semaphore = new Semaphore(concurrency);
        var aggregated = new LinkedHashMap<String, Object>();
        String failureCode = null;
        String failureMessage = null;

        record ChildFork(ScheduledStep step, StructuredTaskScope.Subtask<Outcome> subtask) {}

        try (var scope = StructuredTaskScope.open(
                Joiner.<Outcome>awaitAll(),
                cfg -> cfg.withName("flowable-children-" + parentContext.taskRunId())
                          .withThreadFactory(Thread.ofVirtual().factory()))) {

            var forks = new ArrayList<ChildFork>(spawn.children().size());
            for (var child : spawn.children()) {
                StructuredTaskScope.Subtask<Outcome> subtask = scope.fork(() -> {
                    semaphore.acquire();
                    try {
                        return runChild(child, parentContext, sequence, cancellation);
                    } finally {
                        semaphore.release();
                    }
                });
                forks.add(new ChildFork(child, subtask));
            }

            try {
                scope.join();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return new Outcome.Failed("INTERRUPTED",
                        "Interrupted while awaiting parallel children", Map.of(), false);
            }

            for (var fork : forks) {
                var childId = fork.step().taskDef().id().value();
                var outcome = switch (fork.subtask().state()) {
                    case SUCCESS -> fork.subtask().get();
                    case FAILED -> new Outcome.Crashed(fork.subtask().exception());
                    case UNAVAILABLE -> null;
                };
                switch (outcome) {
                    case null -> { }
                    case Outcome.Succeeded succeeded -> aggregated.put(childId, succeeded.outputs());
                    case Outcome.Failed failed -> {
                        if (failureCode == null) {
                            failureCode = failed.code();
                            failureMessage = "Child " + childId + " failed: " + failed.message();
                        }
                    }
                    case Outcome.WaitUntil _ -> {
                        if (failureCode == null) {
                            failureCode = "WAIT_IN_PARALLEL_CHILD";
                            failureMessage = "Child " + childId
                                    + " requested Wait inside a parallel parent (unsupported)";
                        }
                    }
                    case Outcome.Crashed crashed -> {
                        if (failureCode == null) {
                            var ex = crashed.cause();
                            failureCode = "CHILD_THREW";
                            failureMessage = "Child " + childId + " threw: "
                                    + ex.getClass().getSimpleName() + ": " + ex.getMessage();
                        }
                    }
                }
            }
        }

        if (failureCode != null) {
            log.warn("Flowable {} parallel children failed: {}", parentContext.taskRunId(), failureMessage);
            return new Outcome.Failed(failureCode, failureMessage, Map.of(), false);
        }
        log.info("Flowable {} parallel children completed ({} children, concurrency={})",
                parentContext.taskRunId(), spawn.children().size(), concurrency);
        return new Outcome.Succeeded(aggregated, Map.of());
    }

    private Outcome runChild(ScheduledStep child,
                             ExecutionContext parentContext,
                             TaskRunSequence sequence,
                             CancellationToken cancellation) {
        var task = child.taskDef();
        var kind = registry.require(task.type()).kind();
        var taskRun = taskRunRepository.save(TaskRun.createChild(
                parentContext.executionId(), task.id(), task.type(),
                child.parentTaskRunId(), child.iteration(), sequence.next(), Map.of()).started());
        var context = parentContext.forTaskRun(taskRun.id(), child.contextOverrides());

        var outcome = switch (kind) {
            case RUNNABLE -> toOutcome(taskExecutor.execute(task, context, cancellation));
            case FLOWABLE -> runFlowable(task, context, sequence, cancellation);
        };

        saveEnded(outcome.endedOn(taskRun));
        return outcome;
    }

    // A database write fails on an interrupted virtual thread, and FAIL_FAST interrupts the
    // parent's worker: without this the Child task run would stay RUNNING. Remove with #26, which
    // moves this write into the Execution planner.
    private void saveEnded(TaskRun ended) {
        var interrupted = Thread.interrupted();
        try {
            taskRunRepository.save(ended);
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static Outcome toOutcome(TaskExecutionOutcome result) {
        return switch (result) {
            case TaskExecutionOutcome.Success s -> new Outcome.Succeeded(s.outputs(), s.resolvedInputs());
            case TaskExecutionOutcome.Failure f ->
                    new Outcome.Failed(f.errorCode(), f.errorMessage(), f.resolvedInputs(), f.retryable());
        };
    }
}
