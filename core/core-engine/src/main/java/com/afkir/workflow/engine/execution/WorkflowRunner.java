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
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.StructuredTaskScope.Joiner;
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
            runTaskRuns(planner, sequence, cancellation, concurrencyMax);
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
     * cancelled and the Task runs in flight have completed. The planner and the in-flight
     * count are only ever touched on this thread.
     */
    private void runTaskRuns(ExecutionPlanner planner,
                             TaskRunSequence sequence,
                             CancellationToken cancellation,
                             Integer concurrencyMax) {
        var completions = new LinkedBlockingQueue<Completion>();
        try (var scope = StructuredTaskScope.open(Joiner.<Object>awaitAll(),
                cfg -> cfg.withName("execution-task-runs")
                          .withThreadFactory(Thread.ofVirtual().factory()))) {
            int inFlight = 0;
            try {
                while (true) {
                    if (!cancellation.isCancelled()) {
                        for (var step : planner.ready()) {
                            if (concurrencyMax != null && inFlight >= concurrencyMax) break;
                            var started = planner.start(step);
                            scope.fork(() -> {
                                completions.add(work(started, sequence, cancellation));
                            });
                            inFlight++;
                        }
                    }
                    if (inFlight == 0) break;
                    // Once cancelled, ready() is no longer called, and at the cap a planned Attempt
                    // that is due cannot start, so a wake time that has passed would never clear:
                    // wait for completions only.
                    var capReached = concurrencyMax != null && inFlight >= concurrencyMax;
                    var wake = cancellation.isCancelled() || capReached
                            ? Optional.<Instant>empty()
                            : planner.nextWake();
                    var completion = nextCompletion(completions, wake);
                    if (completion != null) {
                        inFlight--;
                        planner.record(completion.started(), completion.outcome());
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
            planner.record(left.started(), left.outcome());
        }
    }

    private Completion work(StartedTaskRun started, TaskRunSequence sequence, CancellationToken cancellation) {
        try {
            return new Completion(started, stepExecutor.execute(started, sequence, cancellation));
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
