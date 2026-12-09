package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Attempt;
import com.afkir.workflow.domain.execution.AttemptState;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionId;
import com.afkir.workflow.domain.execution.ExecutionRepository;
import com.afkir.workflow.domain.execution.ExecutionSearch;
import com.afkir.workflow.domain.execution.ExecutionState;
import com.afkir.workflow.domain.execution.FailureCause;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.namespace.NamespaceKey;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.Workflow;
import com.afkir.workflow.domain.workflow.WorkflowId;
import com.afkir.workflow.domain.workflow.WorkflowListItem;
import com.afkir.workflow.domain.workflow.WorkflowRepository;
import com.afkir.workflow.domain.workflow.WorkflowRevision;
import com.afkir.workflow.engine.dispatch.ExecutionLeaseRepository;
import com.afkir.workflow.engine.dispatch.LeaseContext;
import com.afkir.workflow.engine.execution.TestPlugins.BlocksUntilInterruptedPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.CrashesOnRetryPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.FailingPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.FailsWhenReleasedPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.FlakyPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.NoContentPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.SlowSucceedPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.ThrowingPlugin;
import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.runtime.RunContextImpl;
import com.afkir.workflow.plugin.builtin.task.ForEach;
import com.afkir.workflow.plugin.builtin.task.Log;
import com.afkir.workflow.plugin.builtin.task.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.afkir.workflow.engine.execution.WorkflowFixtures.dependingOn;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.execution;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.retrying;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.revision;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.task;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class WorkflowRunnerTest {

    private static final LeaseContext LEASE = new LeaseContext("test-worker", Duration.ofMinutes(5));
    private static final String SLOW = "test.SlowSucceedPlugin";
    private static final String FAILING = "test.FailingPlugin";
    private static final String BLOCKING = "test.BlocksUntilInterruptedPlugin";
    private static final String FAILS_WHEN_RELEASED = "test.FailsWhenReleasedPlugin";
    private static final String NO_CONTENT = "test.NoContentPlugin";
    private static final String FOR_EACH = "io.workflowplatform.builtin.ForEach";
    private static final String WAIT = "io.workflowplatform.builtin.Wait";

    private final InMemoryTaskRunRepository taskRuns = new InMemoryTaskRunRepository();
    private final InMemoryExecutionRepository executions = new InMemoryExecutionRepository();
    private final InMemoryWorkflowRepository workflows = new InMemoryWorkflowRepository();
    private final SlowSucceedPlugin slow = new SlowSucceedPlugin();
    private final BlocksUntilInterruptedPlugin blocking = new BlocksUntilInterruptedPlugin();
    private final FailsWhenReleasedPlugin failsWhenReleased = new FailsWhenReleasedPlugin();
    private WorkflowRunner runner;

    @BeforeEach
    void setUp() {
        var mapper = JsonMapper.builder().build();
        var renderer = new IdentityRenderer();
        var registry = new PluginRegistry(
                List.of(new Log(), slow, new FailingPlugin(), new ThrowingPlugin(), new FlakyPlugin(1),
                        new CrashesOnRetryPlugin(), blocking, failsWhenReleased, new NoContentPlugin()),
                List.of(new ForEach(), new Wait()));
        var taskExecutor = new TaskExecutor(registry, mapper, renderer,
                ns -> RunContextImpl.noopSecrets(), event -> { });
        var flowableExecutor = new FlowableExecutor(registry, mapper, renderer,
                ns -> RunContextImpl.noopSecrets(), event -> { });
        var stepExecutor = new StepExecutor(taskExecutor, flowableExecutor, registry);
        runner = new WorkflowRunner(workflows, executions, taskRuns, new GrantedLeases(), stepExecutor);
    }

    @Test
    void shouldStartATaskAsSoonAsItsDependencyFinishedWhileAnUnrelatedTaskStillRuns() {
        var execution = run(revision(
                dependingOn(sleeping("unrelated", 1_500)),
                dependingOn(sleeping("quick", 50)),
                sleeping("after_quick", 50)));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(taskRuns.onlyRun("after_quick").startedAt())
                .isBefore(taskRuns.onlyRun("unrelated").endedAt());
    }

    @Test
    void shouldNeverRunMoreTaskRunsAtOnceThanConcurrencyMax() {
        var tasks = IntStream.range(0, 6)
                .mapToObj(i -> dependingOn(sleeping("task_" + i, 200)))
                .toArray(TaskDefinition[]::new);

        var execution = run(revision(ErrorHandling.FAIL_FAST, 2, tasks));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(slow.totalRuns()).isEqualTo(6);
        assertThat(slow.peakActive()).isEqualTo(2);
    }

    @Test
    void shouldCancelTheTaskRunsInFlightWhenFailFastTrips() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("blocking", BLOCKING, Map.of())),
                sleeping("after_blocking", 10),
                dependingOn(failing("broken")));

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(execution.errorMessage()).isEqualTo("Task broken failed: Fail requested for value=broken");
        var cancelled = taskRuns.onlyRun("blocking");
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: Fail requested for value=broken");
        assertThat(taskRuns.onlyRun("after_blocking").state()).isEqualTo(TaskRunState.SKIPPED);
    }

    @Test
    void shouldSkipRatherThanStartATaskThatBecomesReadyWhenFailFastTripped() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("blocking", BLOCKING, Map.of())),
                dependingOn(task("broken", FAILS_WHEN_RELEASED, Map.of())),
                dependingOn(sleeping("first", 10)),
                sleeping("late", 10));
        taskRuns.holdSave("first", TaskRunState.SUCCESS, failsWhenReleased.release(), blocking.interrupted());

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        var late = taskRuns.onlyRun("late");
        assertThat(late.state()).isEqualTo(TaskRunState.SKIPPED);
        assertThat(late.attempts()).isEmpty();
    }

    @Test
    void shouldCancelWithoutRunningItATaskRunStartedWhenFailFastTripped() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("blocking", BLOCKING, Map.of())),
                dependingOn(task("broken", FAILS_WHEN_RELEASED, Map.of())),
                dependingOn(sleeping("first", 10)),
                sleeping("late", 10));
        taskRuns.holdSave("late", TaskRunState.RUNNING, failsWhenReleased.release(), blocking.interrupted());

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        var late = taskRuns.onlyRun("late");
        assertThat(late.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(late.errorCode()).isEqualTo("CANCELLED");
        assertThat(late.errorMessage()).isEqualTo("Cancelled: Task broken failed: Released to fail");
        assertThat(slow.runsByTask()).doesNotContainKey("late");
    }

    @Test
    void shouldCancelTheChildTaskRunInFlightAndItsParentWhenFailFastTrips() throws Exception {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(forEach("loop", List.of("a"), Map.of(
                        "id", "item", "type", BLOCKING, "config", Map.of()))),
                dependingOn(task("broken", FAILS_WHEN_RELEASED, Map.of())));
        var running = CompletableFuture.supplyAsync(() -> run(revision));
        assertThat(blocking.started().await(10, TimeUnit.SECONDS)).isTrue();

        failsWhenReleased.release().countDown();

        var execution = running.get(10, TimeUnit.SECONDS);
        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(taskRuns.onlyRun("loop").errorCode()).isEqualTo("CANCELLED");
        assertThat(taskRuns.childRuns())
                .extracting(TaskRun::state, TaskRun::errorCode, TaskRun::errorMessage)
                .containsExactly(tuple(TaskRunState.FAILED, "CANCELLED", "Cancelled: Task broken failed: Released to fail"));
    }

    @Test
    void shouldCancelTheTaskRunsInFlightWhenAForEachFailsBecauseOfItsChildUnderFailFast() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("blocking", BLOCKING, Map.of())),
                dependingOn(forEach("loop", List.of("boom"), Map.of(
                        "id", "item", "type", FAILING, "config", Map.of("failOn", "boom", "value", "{{ value }}")))));

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(execution.errorMessage())
                .isEqualTo("Task loop failed: Child item of Iteration 0 failed: Fail requested for value=boom");
        assertThat(taskRuns.onlyRun("blocking").errorCode()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldCancelTheChildTaskRunInFlightInAnotherIterationWhenAChildFailsUnderFailFast() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of("wait", "boom"),
                "concurrency", 2,
                "tasks", List.of(Map.of("id", "item", "type", BLOCKING,
                        "config", Map.of("failOn", "boom", "value", "{{ value }}")))));

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision(loop)));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(execution.errorMessage())
                .isEqualTo("Task loop failed: Child item of Iteration 1 failed: Fail requested for value=boom");
        var cancelled = childRun("item", 0);
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldSaveAFailedExecutionWithTheTaskRunThatCausedIt() {
        var execution = run(revision(sleeping("first", 10), retrying(failing("broken"), 2)));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(executions.findById(execution.id())).get()
                .extracting(Execution::failureCause)
                .isEqualTo(new FailureCause(new TaskId("broken"), 1, 2));
    }

    @Test
    void shouldFailTheTaskRunOfAPluginThatThrowsAndStillReachAVerdict() {
        var revision = revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("crashing", "test.ThrowingPlugin", Map.of())),
                dependingOn(sleeping("other", 50)));

        var execution = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> run(revision));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        var crashed = taskRuns.onlyRun("crashing");
        assertThat(crashed.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(crashed.errorCode()).isEqualTo("UNEXPECTED_ERROR");
        assertThat(crashed.errorMessage()).isEqualTo("PluginBug: kaput");
        assertThat(taskRuns.onlyRun("other").state()).isEqualTo(TaskRunState.SUCCESS);
    }

    @Test
    void shouldStartTheDependentsOfAWaitWhoseWakeTimePassesWhileAnotherTaskRuns() {
        var execution = run(revision(
                dependingOn(sleeping("unrelated", 1_500)),
                dependingOn(waitTask("wait", "PT0.2S")),
                sleeping("after_wait", 10)));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(taskRuns.onlyRun("wait").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("after_wait").startedAt())
                .isBefore(taskRuns.onlyRun("unrelated").endedAt());
    }

    @Test
    void shouldContinueTheIterationOfAChildTaskRunWhoseWakeTimePassesWhileAnotherTaskRuns() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of("a"),
                "tasks", List.of(
                        Map.of("id", "pause", "type", WAIT, "config", Map.of("duration", "PT0.2S")),
                        Map.of("id", "after_pause", "type", SLOW, "config", Map.of("durationMs", 10)))));

        var execution = run(revision(dependingOn(sleeping("unrelated", 1_500)), dependingOn(loop)));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(childRun("pause", 0).state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(childRun("after_pause", 0).startedAt())
                .isBefore(taskRuns.onlyRun("unrelated").endedAt());
    }

    @Test
    void shouldSuspendUntilTheEarliestWakeTimeWhenNothingElseCanRun() {
        var before = Instant.now();

        var execution = run(revision(
                dependingOn(waitTask("long_wait", "PT1H")),
                dependingOn(waitTask("short_wait", "PT5S")),
                sleeping("after_short_wait", 10)));

        assertThat(execution.state()).isEqualTo(ExecutionState.CREATED);
        assertThat(execution.waitUntil())
                .isBetween(before.plusSeconds(5), Instant.now().plusSeconds(5));
        assertThat(taskRuns.onlyRun("short_wait").state()).isEqualTo(TaskRunState.WAITING);
        assertThat(taskRuns.byTaskId("after_short_wait")).isEmpty();
    }

    @Test
    void shouldSuspendUntilTheNextAttemptIsDueAndStartItOnResume() throws InterruptedException {
        var suspended = run(revision(retrying(task("flaky", "test.FlakyPlugin", Map.of()), 2)));

        assertThat(suspended.state()).isEqualTo(ExecutionState.CREATED);
        var planned = taskRuns.onlyRun("flaky");
        assertThat(planned.attempts())
                .extracting(Attempt::number, Attempt::state)
                .containsExactly(tuple(1, AttemptState.FAILED), tuple(2, AttemptState.PENDING));
        assertThat(suspended.waitUntil()).isEqualTo(planned.attempts().getLast().earliestStartAt());

        var resumed = resumeWhenDue(suspended);

        assertThat(resumed.state()).isEqualTo(ExecutionState.SUCCESS);
        var flaky = taskRuns.onlyRun("flaky");
        assertThat(flaky.outputs()).isEqualTo(Map.of("run", 2));
        assertThat(flaky.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "FLAKY"),
                        tuple(2, AttemptState.SUCCESS, null));
    }

    @Test
    void shouldStartAnotherTaskRunWhileTheNextAttemptOfARetriedTaskIsNotDue() {
        var execution = run(revision(ErrorHandling.FAIL_FAST, 1,
                retrying(dependingOn(task("flaky", "test.FlakyPlugin", Map.of())), 2),
                dependingOn(sleeping("other", 300))));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        var attempts = taskRuns.onlyRun("flaky").attempts();
        assertThat(taskRuns.onlyRun("other").startedAt())
                .isBetween(attempts.getFirst().endedAt(), attempts.getLast().startedAt());
    }

    @Test
    void shouldFailTheAttemptThatCrashedWhenARetryThrows() throws InterruptedException {
        var execution = resumeWhenDue(
                run(revision(retrying(task("crashy", "test.CrashesOnRetryPlugin", Map.of()), 2))));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        var crashy = taskRuns.onlyRun("crashy");
        assertThat(crashy.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(crashy.errorCode()).isEqualTo("UNEXPECTED_ERROR");
        assertThat(crashy.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "FLAKY"),
                        tuple(2, AttemptState.FAILED, "UNEXPECTED_ERROR"));
    }

    @Test
    void shouldRunEachTaskOncePlusItsRetriesWhenAnExecutionRunsAgainAfterItsWorkerStopped() throws InterruptedException {
        var revision = revision(sleeping("first", 10), retrying(sleeping("lost", 10), 2), sleeping("after_lost", 10));
        workflows.revisions.put(revision.id(), revision);
        var execution = executions.save(execution(revision));
        taskRuns.stopWorkerOnEnding("lost");

        assertThatThrownBy(() -> runner.run(execution.id(), LEASE))
                .isInstanceOf(InMemoryTaskRunRepository.WorkerStopped.class);
        assertThat(taskRuns.onlyRun("lost").state()).isEqualTo(TaskRunState.RUNNING);

        var resumed = resumeWhenDue(runner.run(execution.id(), LEASE));

        assertThat(resumed.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(slow.runsByTask()).isEqualTo(Map.of("first", 1, "lost", 2, "after_lost", 1));
        assertThat(taskRuns.onlyRun("lost").attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "WORKER_LOST"),
                        tuple(2, AttemptState.SUCCESS, null));
    }

    @Test
    void shouldRunAtMostItsConcurrencyOfIterationsOfAForEachAtOnceWithTheChildrenOfEachInOrder() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of(0, 1, 2, 3, 4, 5),
                "concurrency", 3,
                "tasks", List.of(
                        Map.of("id", "fetch", "type", SLOW, "config", Map.of("durationMs", 100)),
                        Map.of("id", "log_item", "type", SLOW, "config", Map.of("durationMs", 10)))));

        var execution = run(revision(loop));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(slow.peakActive()).isEqualTo(3);
        assertThat(slow.totalRuns()).isEqualTo(12);
        for (int iteration = 0; iteration < 6; iteration++) {
            assertThat(childRun("log_item", iteration).startedAt())
                    .isAfterOrEqualTo(childRun("fetch", iteration).endedAt());
        }
    }

    @Test
    void shouldCountChildTaskRunsInConcurrencyMax() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of(0, 1, 2, 3, 4, 5),
                "concurrency", 6,
                "tasks", List.of(Map.of("id", "item", "type", SLOW, "config", Map.of("durationMs", 100)))));

        var execution = run(revision(ErrorHandling.FAIL_FAST, 2, loop));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        assertThat(slow.peakActive()).isEqualTo(2);
        assertThat(slow.totalRuns()).isEqualTo(6);
    }

    @Test
    void shouldSaveTheOutputsOfAParallelForEachOnItsTaskRun() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of("a", "b"),
                "concurrency", 2,
                "tasks", List.of(Map.of("id", "item", "type", SLOW, "config", Map.of("durationMs", 10)))));

        var execution = run(revision(loop));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        var loopRun = taskRuns.onlyRun("loop");
        assertThat(loopRun.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(loopRun.outputs()).isEqualTo(Map.of("item", List.of(Map.of("durationMs", 10), Map.of("durationMs", 10))));
    }

    @Test
    void shouldRunTheChildrenOfAForEachBeforeItsDependents() {
        var execution = run(revision(
                forEach("loop", List.of("a", "b"), Map.of(
                        "id", "item", "type", SLOW, "config", Map.of("durationMs", 50))),
                sleeping("after_loop", 10)));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        var children = taskRuns.childRuns();
        assertThat(children).extracting(TaskRun::state)
                .containsExactly(TaskRunState.SUCCESS, TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("loop").outputs())
                .isEqualTo(Map.of("item", List.of(Map.of("durationMs", 50), Map.of("durationMs", 50))));
        var lastChildEnd = children.stream().map(TaskRun::endedAt).max(Comparator.naturalOrder()).orElseThrow();
        assertThat(taskRuns.onlyRun("after_loop").startedAt()).isAfterOrEqualTo(lastChildEnd);
    }

    @Test
    void shouldFailAForEachWhoseChildFailedAndRunNoLaterChildOfItsIteration() {
        var loop = task("loop", FOR_EACH, Map.of(
                "values", List.of("ok", "boom"),
                "tasks", List.of(
                        Map.of("id", "item", "type", FAILING, "config", Map.of("failOn", "boom", "value", "{{ value }}")),
                        Map.of("id", "after_item", "type", SLOW, "config", Map.of("durationMs", 10)))));

        var execution = run(revision(loop, sleeping("after_loop", 10)));

        assertThat(execution.state()).isEqualTo(ExecutionState.FAILED);
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple("item", 0, TaskRunState.SUCCESS),
                        tuple("after_item", 0, TaskRunState.SUCCESS),
                        tuple("item", 1, TaskRunState.FAILED),
                        tuple("after_item", 1, TaskRunState.SKIPPED));
        assertThat(taskRuns.onlyRun("after_loop").state()).isEqualTo(TaskRunState.SKIPPED);
    }

    @Test
    void shouldKeepANullOutputFieldWhenTheTaskSucceeds() {
        var noContent = new LinkedHashMap<String, Object>();
        noContent.put("status", 204);
        noContent.put("body", null);

        var execution = run(revision(
                task("call", NO_CONTENT, Map.of()),
                dependingOn(sleeping("after_call", 10), "call")));

        assertThat(execution.state()).isEqualTo(ExecutionState.SUCCESS);
        var call = taskRuns.onlyRun("call");
        assertThat(call.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(call.outputs()).isEqualTo(noContent);
        assertThat(call.attempts())
                .extracting(Attempt::state, Attempt::outputs)
                .containsExactly(tuple(AttemptState.SUCCESS, noContent));
        assertThat(taskRuns.onlyRun("after_call").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(execution.outputs()).containsEntry("call", noContent);
    }

    private Execution run(WorkflowRevision revision) {
        workflows.revisions.put(revision.id(), revision);
        var execution = executions.save(execution(revision));
        return runner.run(execution.id(), LEASE);
    }

    /** Runs a suspended Execution again once its wake time has passed, as the dispatcher would. */
    private Execution resumeWhenDue(Execution suspended) throws InterruptedException {
        assertThat(suspended.state()).isEqualTo(ExecutionState.CREATED);
        Thread.sleep(Math.max(0, Duration.between(Instant.now(), suspended.waitUntil()).toMillis() + 1));
        return runner.run(suspended.id(), LEASE);
    }

    private TaskRun childRun(String taskId, int iteration) {
        return taskRuns.childRuns().stream()
                .filter(child -> child.taskId().value().equals(taskId) && child.iteration() == iteration)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No Child task run " + taskId + " of Iteration " + iteration));
    }

    private static TaskDefinition sleeping(String id, int durationMs) {
        return task(id, SLOW, Map.of("durationMs", durationMs));
    }

    private static TaskDefinition failing(String id) {
        return task(id, FAILING, Map.of("failOn", id, "value", id));
    }

    private static TaskDefinition waitTask(String id, String duration) {
        return task(id, WAIT, Map.of("duration", duration));
    }

    private static TaskDefinition forEach(String id, List<?> values, Map<String, Object> child) {
        return task(id, FOR_EACH, Map.of("values", values, "tasks", List.of(child)));
    }

    private static final class InMemoryExecutionRepository implements ExecutionRepository {
        private final Map<ExecutionId, Execution> store = new ConcurrentHashMap<>();

        @Override
        public Execution save(Execution execution) {
            store.put(execution.id(), execution);
            return execution;
        }

        @Override
        public Optional<Execution> findById(ExecutionId id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public List<Execution> findByWorkflowId(WorkflowId workflowId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Execution> search(ExecutionSearch search) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class InMemoryWorkflowRepository implements WorkflowRepository {
        private final Map<UUID, WorkflowRevision> revisions = new ConcurrentHashMap<>();

        @Override
        public Optional<WorkflowRevision> findRevisionById(UUID revisionId) {
            return Optional.ofNullable(revisions.get(revisionId));
        }

        @Override
        public Workflow save(Workflow workflow) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkflowRevision saveRevision(WorkflowRevision revision) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Workflow> findById(WorkflowId id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Workflow> findByNamespaceKey(NamespaceKey namespaceKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<WorkflowListItem> findAllSummaries() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<WorkflowRevision> findRevisions(WorkflowId workflowId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int nextRevisionNumber(WorkflowId workflowId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class GrantedLeases implements ExecutionLeaseRepository {
        @Override
        public List<ExecutionId> leaseReady(String workerId, Duration leaseTtl, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean renewLease(ExecutionId id, String workerId, Duration newTtl) {
            return true;
        }

        @Override
        public void releaseLease(ExecutionId id, String workerId) {
        }

        @Override
        public int recoverOrphanedExecutions() {
            throw new UnsupportedOperationException();
        }
    }
}
