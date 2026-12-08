package com.afkir.workflow.engine.execution;

import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.runtime.CancellationToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class StepExecutor {

    private static final Logger log = LoggerFactory.getLogger(StepExecutor.class);

    private final TaskExecutor taskExecutor;
    private final FlowableExecutor flowableExecutor;
    private final PluginRegistry registry;

    public StepExecutor(TaskExecutor taskExecutor,
                        FlowableExecutor flowableExecutor,
                        PluginRegistry registry) {
        this.taskExecutor = taskExecutor;
        this.flowableExecutor = flowableExecutor;
        this.registry = registry;
    }

    /**
     * Runs one Attempt of a started Task run to its end on the calling thread and says how it
     * ended. It saves nothing: the Task run, and the Child task runs a Flowable task spawns,
     * are left to the planner.
     */
    public Outcome execute(StartedTaskRun started, CancellationToken cancellation) {
        return switch (registry.require(started.task().type()).kind()) {
            case RUNNABLE -> runRunnable(started, cancellation);
            case FLOWABLE -> runFlowable(started);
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

    private Outcome runFlowable(StartedTaskRun started) {
        return switch (flowableExecutor.execute(started.task(), started.context())) {
            case StepResult.Continue c -> new Outcome.Succeeded(c.outputs(), Map.of());
            case StepResult.Wait w -> new Outcome.WaitUntil(w.until());
            case StepResult.Fail f -> new Outcome.Failed(f.code(), f.message(), Map.of(), false);
            case StepResult.Spawn spawn -> new Outcome.Spawned(spawn.children(), spawn.concurrency());
        };
    }

    private static Outcome toOutcome(TaskExecutionOutcome result) {
        return switch (result) {
            case TaskExecutionOutcome.Success s -> new Outcome.Succeeded(s.outputs(), s.resolvedInputs());
            case TaskExecutionOutcome.Failure f ->
                    new Outcome.Failed(f.errorCode(), f.errorMessage(), f.resolvedInputs(), f.retryable());
        };
    }
}
