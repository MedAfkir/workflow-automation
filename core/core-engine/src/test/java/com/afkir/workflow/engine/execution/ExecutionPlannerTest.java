package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.afkir.workflow.engine.execution.WorkflowFixtures.NOOP;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.allowingFailure;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.dependingOn;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.execution;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.revision;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.task;
import static org.assertj.core.api.Assertions.assertThat;

class ExecutionPlannerTest {

    private static final Instant NOON = Instant.parse("2026-12-05T12:00:00Z");

    private final InMemoryTaskRunRepository taskRuns = new InMemoryTaskRunRepository();

    @Test
    void shouldStartATaskOnlyAfterTheTaskDeclaredBeforeItSucceeded() {
        var planner = open(revision(task("first"), task("second")));

        assertThat(taskIds(planner.ready())).containsExactly("first");
        var first = planner.start(planner.ready().getFirst());
        assertThat(planner.ready()).isEmpty();

        planner.record(first, succeeded(Map.of("n", 1)));

        assertThat(taskIds(planner.ready())).containsExactly("second");
    }

    @Test
    void shouldStartATaskThatDeclaresNoDependenciesAlongsideTheFirstTask() {
        var planner = open(revision(
                task("first"),
                dependingOn(task("independent")),
                task("after_independent")));

        assertThat(taskIds(planner.ready())).containsExactly("first", "independent");
    }

    @Test
    void shouldReturnReadyTasksInDeclaredOrder() {
        var planner = open(revision(
                dependingOn(task("zulu")),
                dependingOn(task("alpha")),
                dependingOn(task("mike"), "zulu", "alpha"),
                dependingOn(task("bravo"))));

        assertThat(taskIds(planner.ready())).containsExactly("zulu", "alpha", "bravo");
    }

    @Test
    void shouldWaitForEveryDeclaredDependency() {
        var planner = open(revision(
                dependingOn(task("left")),
                dependingOn(task("right")),
                dependingOn(task("join"), "left", "right")));
        var left = planner.start(stepFor(planner, "left"));
        var right = planner.start(stepFor(planner, "right"));

        planner.record(left, succeeded(Map.of()));
        assertThat(planner.ready()).isEmpty();

        planner.record(right, succeeded(Map.of()));
        assertThat(taskIds(planner.ready())).containsExactly("join");
    }

    @Test
    void shouldSucceedWithTheOutputsOfEveryTaskWhenAllTasksSucceeded() {
        var planner = open(revision(task("first"), task("second")));

        planner.record(planner.start(stepFor(planner, "first")), succeeded(Map.of("n", 1)));
        planner.record(planner.start(stepFor(planner, "second")), succeeded(Map.of("n", 2)));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of(
                "first", Map.of("n", 1),
                "second", Map.of("n", 2))));
        assertThat(taskRuns.onlyRun("second").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("second").outputs()).containsEntry("n", 2);
    }

    @Test
    void shouldStartNothingNewAndFailWhenATaskFailsUnderFailFast() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("broken")),
                dependingOn(task("slow")),
                task("after_slow")));
        var broken = planner.start(stepFor(planner, "broken"));
        var slow = planner.start(stepFor(planner, "slow"));

        planner.record(broken, failed("BOOM", "it broke"));
        planner.record(slow, succeeded(Map.of()));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Failed("Task broken failed: it broke"));
        assertThat(taskRuns.onlyRun("broken").state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskRuns.onlyRun("broken").errorCode()).isEqualTo("BOOM");
        assertThat(taskRuns.byTaskId("after_slow")).isEmpty();
    }

    @Test
    void shouldRunOnlyTheIndependentBranchAndFailWhenATaskFailsUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("broken")),
                task("after_broken"),
                dependingOn(task("other")),
                task("after_other")));
        var broken = planner.start(stepFor(planner, "broken"));
        var other = planner.start(stepFor(planner, "other"));

        planner.record(broken, failed("BOOM", "it broke"));
        planner.record(other, succeeded(Map.of()));
        assertThat(taskIds(planner.ready())).containsExactly("after_other");
        planner.record(planner.start(stepFor(planner, "after_other")), succeeded(Map.of()));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Failed("One or more tasks failed"));
        assertThat(taskRuns.byTaskId("after_broken")).isEmpty();
    }

    @Test
    void shouldKeepStartingTasksWhenATaskThatAllowsFailureFailsUnderFailFast() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                allowingFailure(dependingOn(task("optional"))),
                dependingOn(task("other")),
                task("after_other")));
        var optional = planner.start(stepFor(planner, "optional"));
        var other = planner.start(stepFor(planner, "other"));

        planner.record(optional, failed("BOOM", "it broke"));
        planner.record(other, succeeded(Map.of()));

        assertThat(taskIds(planner.ready())).containsExactly("after_other");
    }

    @Test
    void shouldFailTheTaskRunOfAWorkerThatCrashed() {
        var planner = open(revision(task("crashing")));
        var crashing = planner.start(stepFor(planner, "crashing"));

        planner.record(crashing, new Outcome.Crashed(new IllegalStateException("kaput")));

        var taskRun = taskRuns.onlyRun("crashing");
        assertThat(taskRun.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskRun.errorCode()).isEqualTo("UNEXPECTED_ERROR");
        assertThat(taskRun.errorMessage()).isEqualTo("IllegalStateException: kaput");
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task crashing failed: IllegalStateException: kaput"));
    }

    @Test
    void shouldStartNothingNewAndSuspendUntilTheLatestWakeTimeOnceATaskWaits() {
        var planner = open(revision(
                dependingOn(task("short_wait")),
                dependingOn(task("long_wait")),
                dependingOn(task("slow")),
                task("after_slow")));
        var shortWait = planner.start(stepFor(planner, "short_wait"));
        var longWait = planner.start(stepFor(planner, "long_wait"));
        var slow = planner.start(stepFor(planner, "slow"));

        planner.record(shortWait, new Outcome.WaitUntil(NOON));
        planner.record(longWait, new Outcome.WaitUntil(NOON.plusSeconds(60)));
        planner.record(slow, succeeded(Map.of()));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusSeconds(60)));
        assertThat(taskRuns.onlyRun("short_wait").state()).isEqualTo(TaskRunState.WAITING);
    }

    @Test
    void shouldFailRatherThanSuspendWhenFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("waiting")),
                dependingOn(task("broken"))));
        var waiting = planner.start(stepFor(planner, "waiting"));
        var broken = planner.start(stepFor(planner, "broken"));

        planner.record(waiting, new Outcome.WaitUntil(NOON));
        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(planner.verdict()).isEqualTo(new Verdict.Failed("Task broken failed: it broke"));
    }

    @Test
    void shouldNotRerunATaskThatSucceededBeforeTheExecutionResumed() {
        var revision = revision(task("first"), task("second"));
        var execution = execution(revision);
        var first = TaskRun.create(execution.id(), new TaskId("first"), NOOP, 1, Map.of())
                .started().succeeded(Map.of("n", 1));

        var planner = open(revision, execution, List.of(first));

        assertThat(taskIds(planner.ready())).containsExactly("second");
        var second = planner.start(stepFor(planner, "second"));
        assertThat(second.context().previousOutputs()).containsEntry("first", Map.of("n", 1));
        assertThat(second.taskRun().sequence()).isEqualTo(2);
    }

    @Test
    void shouldTreatAWaitingTaskRunAsSucceededWhenTheExecutionResumes() {
        var revision = revision(task("wait"), task("after_wait"));
        var execution = execution(revision);
        var wait = taskRuns.save(TaskRun.create(execution.id(), new TaskId("wait"), NOOP, 1, Map.of())
                .started().waiting());

        var planner = open(revision, execution, List.of(wait));

        assertThat(taskIds(planner.ready())).containsExactly("after_wait");
        assertThat(taskRuns.onlyRun("wait").state()).isEqualTo(TaskRunState.SUCCESS);
    }

    private static ScheduledStep stepFor(ExecutionPlanner planner, String taskId) {
        return planner.ready().stream()
                .filter(step -> step.taskDef().id().value().equals(taskId))
                .findFirst()
                .orElseThrow(() -> new AssertionError(taskId + " is not ready"));
    }

    private ExecutionPlanner open(WorkflowRevision revision) {
        return open(revision, execution(revision), List.of());
    }

    private ExecutionPlanner open(WorkflowRevision revision, Execution execution, List<TaskRun> rows) {
        var planner = new ExecutionPlanner(taskRuns, TaskRunSequence.after(rows));
        planner.open(execution, revision, rows);
        return planner;
    }

    private static Outcome succeeded(Map<String, Object> outputs) {
        return new Outcome.Succeeded(outputs, Map.of());
    }

    private static Outcome failed(String code, String message) {
        return new Outcome.Failed(code, message, Map.of());
    }

    private static List<String> taskIds(List<ScheduledStep> steps) {
        return steps.stream().map(step -> step.taskDef().id().value()).toList();
    }
}
