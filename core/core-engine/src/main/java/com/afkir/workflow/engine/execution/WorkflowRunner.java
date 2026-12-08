package com.afkir.workflow.engine.execution;

import com.afkir.workflow.engine.dispatch.ExecutionLeaseRepository;
import com.afkir.workflow.engine.dispatch.LeaseContext;
import com.afkir.workflow.engine.runtime.CancellationToken;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.ExecutionRepository;
import com.afkir.workflow.domain.execution.ExecutionState;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.workflow.WorkflowRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.StructuredTaskScope.Joiner;
import java.util.concurrent.StructuredTaskScope.Subtask;
import java.util.concurrent.TimeUnit;

@Component
public class WorkflowRunner {

    private static final Logger log = LoggerFactory.getLogger(WorkflowRunner.class);

    private final WorkflowRepository workflowRepository;
    private final ExecutionRepository executionRepository;
    private final TaskRunRepository taskRunRepository;
    private final ExecutionLeaseRepository leaseRepository;
    private final StepExecutor stepExecutor;

    public WorkflowRunner(WorkflowRepository workflowRepository,
                          ExecutionRepository executionRepository,
                          TaskRunRepository taskRunRepository,
                          ExecutionLeaseRepository leaseRepository,
                          StepExecutor stepExecutor) {
        this.workflowRepository = workflowRepository;
        this.executionRepository = executionRepository;
        this.taskRunRepository = taskRunRepository;
        this.leaseRepository = leaseRepository;
        this.stepExecutor = stepExecutor;
    }

    public Execution run(ExecutionId executionId, LeaseContext lease) {
        var execution = executionRepository.findById(executionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Execution not found: " + executionId));
        final var revisionId = execution.workflowRevisionId();
        var revision = workflowRepository.findRevisionById(revisionId)
                .orElseThrow(() -> new IllegalStateException(
                        "WorkflowRevision not found: " + revisionId));

        var existingRuns = taskRunRepository.findByExecutionIdOrderBySequence(executionId);
        var sequence = TaskRunSequence.after(existingRuns);
        var planner = new ExecutionPlanner(taskRunRepository, sequence, InstantSource.system());
        planner.open(execution, revision, existingRuns);

        var concurrencyMax = revision.definition().concurrency().max();
        log.info("Starting/resuming execution {} (errorHandling={}, concurrency.max={})",
                executionId, revision.definition().errorHandling(), concurrencyMax);

        var workingExecution = execution.state() == ExecutionState.CREATED
                ? saveExecutionState(execution.started())
                : execution;

        var cancellation = new CancellationToken();
        var leaseRenewer = startLeaseRenewer(executionId, lease, cancellation);

        try {
            runTaskRuns(planner, cancellation, concurrencyMax);
            return conclude(planner, workingExecution, cancellation);
        } finally {
            leaseRenewer.shutdown();
            try {
                leaseRepository.releaseLease(executionId, lease.workerId());
            } catch (Exception e) {
                log.warn("Failed to release lease for {}: {}", executionId, e.getMessage());
            }
        }
    }

    /**
     * Starts every ready Task run up to {@code concurrencyMax} in flight, records each one as
     * it completes, and returns once nothing is in flight and nothing is ready, or once
     * cancelled and the Task runs in flight have completed. Once FAIL_FAST trips, the scope is
     * cancelled, which interrupts the Task runs in flight; they are recorded once they have
     * ended. The planner and the Task runs in flight are only ever touched on this thread.
     */
    private void runTaskRuns(ExecutionPlanner planner,
                             CancellationToken cancellation,
                             Integer concurrencyMax) {
        var completions = new LinkedBlockingQueue<Completion>();
        var inFlight = new HashMap<UUID, StartedTaskRun>();
        try (var scope = StructuredTaskScope.open(
                new FailFastJoiner(planner, cancellation),
                cfg -> cfg.withName("execution-task-runs")
                          .withThreadFactory(Thread.ofVirtual().factory()))) {
            try {
                while (true) {
                    if (!cancellation.isCancelled()) {
                        for (var step : planner.ready()) {
                            // FAIL_FAST tripped on a worker: a step left unstarted is saved SKIPPED
                            // once the trip is recorded.
                            if (scope.isCancelled()) break;
                            if (concurrencyMax != null && inFlight.size() >= concurrencyMax) break;
                            var started = planner.start(step);
                            inFlight.put(started.taskRun().id(), started);
                            // Queued before the forked work returns, so the completion that trips
                            // FAIL_FAST is recorded ahead of every Task run its cancel interrupts.
                            scope.fork(() -> {
                                var completion = work(started, cancellation);
                                completions.add(completion);
                                return completion;
                            });
                        }
                    }
                    // A fork made after FAIL_FAST cancelled the scope never runs, so it would
                    // never complete: join the scope instead of waiting for each Task run.
                    if (inFlight.isEmpty() || scope.isCancelled()) break;
                    // Once cancelled, ready() is no longer called, and at the cap a planned Attempt
                    // that is due cannot start, so a wake time that has passed would never clear:
                    // wait for completions only.
                    var capReached = concurrencyMax != null && inFlight.size() >= concurrencyMax;
                    var wake = cancellation.isCancelled() || capReached
                            ? Optional.<Instant>empty()
                            : planner.nextWake();
                    var completion = nextCompletion(completions, wake);
                    if (completion != null) {
                        inFlight.remove(completion.started().taskRun().id());
                        planner.record(completion.started(), completion.outcome());
                        // FAIL_FAST can trip on an outcome that does not trip it by itself, such
                        // as a Child task run's Wait, recorded as a failure. The Joiner only sees
                        // the trip when a fork asks it, so this one does.
                        if (planner.failFastTripped() && !scope.isCancelled()) scope.fork(() -> null);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancellation.cancel();
            }
            try {
                scope.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // Task runs the closing scope interrupted still posted how they ended.
        for (Completion left; (left = completions.poll()) != null; ) {
            inFlight.remove(left.started().taskRun().id());
            planner.record(left.started(), left.outcome());
        }
        // Forked after FAIL_FAST cancelled the scope, so it never ran and posted nothing.
        for (var neverRan : inFlight.values()) {
            planner.record(neverRan, new Outcome.Failed(
                    "CANCELLED", "Cancelled before it ran", Map.of(), false));
        }
    }

    // Cancels the scope once FAIL_FAST trips. Once the lease is lost or a Kill is requested, the
    // Task runs in flight are awaited as before, not interrupted.
    private static final class FailFastJoiner implements Joiner<Completion, Void> {
        private final ExecutionPlanner planner;
        private final CancellationToken cancellation;

        FailFastJoiner(ExecutionPlanner planner, CancellationToken cancellation) {
            this.planner = planner;
            this.cancellation = cancellation;
        }

        // Called by fork(), which only the runner thread may call, so it may read the planner.
        @Override
        public boolean onFork(Subtask<Completion> forked) {
            Joiner.super.onFork(forked);
            return !cancellation.isCancelled() && planner.failFastTripped();
        }

        // Called on the worker that completed, so it reads only the immutable snapshot.
        @Override
        public boolean onComplete(Subtask<Completion> completed) {
            Joiner.super.onComplete(completed);
            return !cancellation.isCancelled()
                    && completed.state() == Subtask.State.SUCCESS
                    && completed.get().tripsFailFast();
        }

        @Override
        public Void result() {
            return null;
        }
    }

    private Completion work(StartedTaskRun started, CancellationToken cancellation) {
        try {
            return new Completion(started, stepExecutor.execute(started, cancellation));
        } catch (Throwable t) {
            log.error("Task run {} of task {} crashed: {}",
                    started.taskRun().id(), started.task().id().value(), t.toString(), t);
            return new Completion(started, new Outcome.Crashed(t));
        }
    }

    /** The next completion, or null once {@code wake} has passed without one. */
    private static Completion nextCompletion(BlockingQueue<Completion> completions,
                                             Optional<Instant> wake) throws InterruptedException {
        if (wake.isEmpty()) {
            return completions.take();
        }
        var timeout = Duration.between(Instant.now(), wake.get());
        return completions.poll(Math.max(0, timeout.toNanos()), TimeUnit.NANOSECONDS);
    }

    private Execution conclude(ExecutionPlanner planner,
                               Execution workingExecution,
                               CancellationToken cancellation) {
        var executionId = workingExecution.id();
        if (cancellation.isCancelled()) {
            log.info("Execution {} cancelled (lease lost or kill requested)", executionId);
            return saveExecutionState(workingExecution.killRequested());
        }
        return switch (planner.verdict()) {
            case Verdict.Succeeded succeeded -> {
                log.info("Execution {} completed successfully", executionId);
                yield saveExecutionState(workingExecution.succeeded(succeeded.outputs()));
            }
            case Verdict.Failed failed -> {
                log.warn("Execution {} failed: {}", executionId, failed.reason());
                yield saveExecutionState(workingExecution.failed(failed.reason()));
            }
            case Verdict.Suspended suspended -> {
                log.info("Execution {} suspending until {}", executionId, suspended.until());
                yield saveExecutionState(workingExecution.suspended(suspended.until()));
            }
        };
    }

    private ScheduledExecutorService startLeaseRenewer(ExecutionId executionId,
                                                      LeaseContext lease,
                                                      CancellationToken cancellation) {
        var scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            var t = new Thread(r, "lease-renewer-" + executionId.value());
            t.setDaemon(true);
            return t;
        });
        long periodSeconds = Math.max(10, lease.ttl().toSeconds() / 3);
        scheduler.scheduleAtFixedRate(
                () -> {
                    try {
                        boolean renewed = leaseRepository.renewLease(
                                executionId, lease.workerId(), lease.ttl());
                        if (!renewed) {
                            log.warn("Lease lost for {} - another worker stole it. " +
                                    "Cancelling current run.", executionId);
                            cancellation.cancel();
                        } else {
                            log.debug("Lease renewed for {} (next in {}s)", executionId, periodSeconds);
                        }
                    } catch (Exception e) {
                        log.error("Lease renewal failed for {}: {}", executionId, e.getMessage());
                    }
                },
                periodSeconds, periodSeconds, TimeUnit.SECONDS);
        return scheduler;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected Execution saveExecutionState(Execution exec) {
        return executionRepository.save(exec);
    }
}
