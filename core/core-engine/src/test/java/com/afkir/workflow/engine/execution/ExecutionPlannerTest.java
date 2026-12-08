package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Attempt;
import com.afkir.workflow.domain.execution.AttemptState;
import com.afkir.workflow.domain.execution.ChildTask;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.FailureCause;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.afkir.workflow.engine.execution.WorkflowFixtures.NOOP;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.allowingFailure;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.dependingOn;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.execution;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.retrying;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.revision;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.task;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ExecutionPlannerTest {

    private static final Instant NOON = Instant.parse("2026-12-05T12:00:00Z");

    private final InMemoryTaskRunRepository taskRuns = new InMemoryTaskRunRepository();
    private Instant now = NOON;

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
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
        assertThat(taskRuns.onlyRun("broken").state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskRuns.onlyRun("broken").errorCode()).isEqualTo("BOOM");
    }

    @Test
    void shouldNameTheTaskRunWhoseFailureFailsTheExecutionWithItsLastAttemptOutOfTheMaximum() {
        var planner = open(revision(retrying(task("fetch_billing"), 3)));
        planner.record(planner.start(stepFor(planner, "fetch_billing")), retryableFailure("HTTP_500", "first"));
        now = NOON.plusMillis(50);
        planner.record(planner.start(stepFor(planner, "fetch_billing")), retryableFailure("HTTP_500", "second"));
        now = NOON.plusMillis(100);

        planner.record(planner.start(stepFor(planner, "fetch_billing")), retryableFailure("HTTP_500", "third"));

        assertThat(planner.verdict()).isEqualTo(
                new Verdict.Failed("Task fetch_billing failed: third", cause("fetch_billing", 3, 3)));
    }

    @Test
    void shouldNameTheFirstTaskRunToFailForGoodWhenSeveralFailUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null,
                retrying(dependingOn(task("fetch_billing")), 2),
                dependingOn(task("fetch_crm"))));
        var billing = planner.start(stepFor(planner, "fetch_billing"));
        var crm = planner.start(stepFor(planner, "fetch_crm"));
        planner.record(billing, retryableFailure("HTTP_500", "first"));
        planner.record(crm, failed("HTTP_500", "it broke"));
        now = NOON.plusMillis(50);

        planner.record(planner.start(stepFor(planner, "fetch_billing")), retryableFailure("HTTP_500", "second"));

        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("fetch_crm", 1, 1)));
    }

    @Test
    void shouldSkipEveryTaskDownstreamOfAFailureUnderFailFast() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                task("broken"),
                task("after_broken"),
                task("after_after_broken")));

        planner.record(planner.start(stepFor(planner, "broken")), failed("BOOM", "it broke"));

        assertThat(taskRuns.onlyRun("after_broken").state()).isEqualTo(TaskRunState.SKIPPED);
        assertThat(taskRuns.onlyRun("after_after_broken").state()).isEqualTo(TaskRunState.SKIPPED);
    }

    @Test
    void shouldSkipEveryTaskThatNeverStartedWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("broken")),
                dependingOn(task("slow")),
                task("after_slow"),
                dependingOn(task("other"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.start(stepFor(planner, "slow"));

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(List.of(taskRuns.onlyRun("after_slow"), taskRuns.onlyRun("other")))
                .allSatisfy(skipped -> {
                    assertThat(skipped.state()).isEqualTo(TaskRunState.SKIPPED);
                    assertThat(skipped.attempts()).isEmpty();
                });
        assertThat(taskRuns.onlyRun("slow").state()).isEqualTo(TaskRunState.RUNNING);
    }

    @Test
    void shouldSkipEveryTaskDownstreamOfAFailureWhileTheIndependentBranchFinishesUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("broken")),
                task("after_broken"),
                task("after_after_broken"),
                dependingOn(task("other")),
                task("after_other")));
        var broken = planner.start(stepFor(planner, "broken"));
        var other = planner.start(stepFor(planner, "other"));

        planner.record(broken, failed("BOOM", "it broke"));
        planner.record(other, succeeded(Map.of()));
        assertThat(taskIds(planner.ready())).containsExactly("after_other");
        planner.record(planner.start(stepFor(planner, "after_other")), succeeded(Map.of()));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("broken", 1, 1)));
        assertThat(List.of(taskRuns.onlyRun("after_broken"), taskRuns.onlyRun("after_after_broken")))
                .allSatisfy(skipped -> {
                    assertThat(skipped.state()).isEqualTo(TaskRunState.SKIPPED);
                    assertThat(skipped.attempts()).isEmpty();
                });
        assertThat(taskRuns.onlyRun("after_other").state()).isEqualTo(TaskRunState.SUCCESS);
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
    void shouldStartTheDependentsOfAFailedTaskThatAllowsFailure() {
        var planner = open(revision(allowingFailure(task("optional")), task("after_optional")));

        planner.record(planner.start(stepFor(planner, "optional")), failed("BOOM", "it broke"));

        assertThat(taskRuns.onlyRun("optional").state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskIds(planner.ready())).containsExactly("after_optional");
    }

    @Test
    void shouldSucceedWhenOnlyATaskThatAllowsFailureFailed() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                allowingFailure(task("optional")),
                task("after_optional")));
        planner.record(planner.start(stepFor(planner, "optional")), failed("BOOM", "it broke"));

        planner.record(planner.start(stepFor(planner, "after_optional")), succeeded(Map.of("n", 1)));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("after_optional", Map.of("n", 1))));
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
                .isEqualTo(new Verdict.Failed("Task crashing failed: IllegalStateException: kaput",
                        cause("crashing", 1, 1)));
    }

    @Test
    void shouldHoldBackOnlyTheDependentsOfAWaitingTaskRun() {
        var planner = open(revision(
                dependingOn(task("wait")),
                task("after_wait"),
                dependingOn(task("other")),
                task("after_other")));
        var wait = planner.start(stepFor(planner, "wait"));
        var other = planner.start(stepFor(planner, "other"));

        planner.record(wait, new Outcome.WaitUntil(NOON.plusSeconds(60)));
        planner.record(other, succeeded(Map.of()));
        assertThat(taskIds(planner.ready())).containsExactly("after_other");
        planner.record(planner.start(stepFor(planner, "after_other")), succeeded(Map.of()));

        assertThat(planner.ready()).isEmpty();
        assertThat(taskRuns.onlyRun("after_other").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("wait").state()).isEqualTo(TaskRunState.WAITING);
        assertThat(taskRuns.byTaskId("after_wait")).isEmpty();
    }

    @Test
    void shouldSaveAWaitingTaskRunWithItsWakeTimeThenSucceedWithTheSameOutputs() {
        var planner = open(revision(task("wait"), task("after_wait")));
        var wait = planner.start(stepFor(planner, "wait"));

        planner.record(wait, new Outcome.WaitUntil(NOON.plusSeconds(60)));

        var waiting = taskRuns.onlyRun("wait");
        assertThat(waiting.state()).isEqualTo(TaskRunState.WAITING);
        assertThat(waiting.outputs()).isEqualTo(Map.of("until", "2026-12-05T12:01:00Z"));
        assertThat(planner.ready()).isEmpty();

        now = NOON.plusSeconds(60);

        assertThat(taskIds(planner.ready())).containsExactly("after_wait");
        var woken = taskRuns.onlyRun("wait");
        assertThat(woken.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(woken.outputs()).isEqualTo(Map.of("until", "2026-12-05T12:01:00Z"));
    }

    @Test
    void shouldGiveTheDependentsOfAWaitItsWakeTimeAsOutputsUntil() {
        var planner = open(revision(task("wait"), task("after_wait")));
        planner.record(planner.start(stepFor(planner, "wait")), new Outcome.WaitUntil(NOON));

        var afterWait = planner.start(stepFor(planner, "after_wait"));

        var resolved = new IdentityRenderer().resolve(
                Map.of("value", "{{ outputs.wait.until }}"), afterWait.context().templateContext());
        assertThat(resolved).containsEntry("value", "2026-12-05T12:00:00Z");
    }

    @Test
    void shouldWakeAtTheEarliestWakeTimeWhileTaskRunsWait() {
        var planner = open(revision(
                dependingOn(task("long_wait")),
                dependingOn(task("short_wait")),
                task("after_short_wait")));
        var longWait = planner.start(stepFor(planner, "long_wait"));
        var shortWait = planner.start(stepFor(planner, "short_wait"));
        assertThat(planner.nextWake()).isEmpty();

        planner.record(longWait, new Outcome.WaitUntil(NOON.plusSeconds(3_600)));
        planner.record(shortWait, new Outcome.WaitUntil(NOON.plusSeconds(5)));
        assertThat(planner.nextWake()).contains(NOON.plusSeconds(5));

        now = NOON.plusSeconds(5);
        assertThat(taskIds(planner.ready())).containsExactly("after_short_wait");
        assertThat(planner.nextWake()).contains(NOON.plusSeconds(3_600));
    }

    @Test
    void shouldSuspendUntilTheEarliestWakeTimeWhenOnlyWaitingTaskRunsRemain() {
        var planner = open(revision(
                dependingOn(task("long_wait")),
                dependingOn(task("short_wait"))));
        var longWait = planner.start(stepFor(planner, "long_wait"));
        var shortWait = planner.start(stepFor(planner, "short_wait"));

        planner.record(longWait, new Outcome.WaitUntil(NOON.plusSeconds(3_600)));
        planner.record(shortWait, new Outcome.WaitUntil(NOON.plusSeconds(5)));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusSeconds(5)));
    }

    @Test
    void shouldSuspendWhileATaskRunIsWaitingWhenAnotherTaskFailedUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("wait")),
                task("after_wait"),
                dependingOn(task("broken"))));
        var wait = planner.start(stepFor(planner, "wait"));
        var broken = planner.start(stepFor(planner, "broken"));

        planner.record(wait, new Outcome.WaitUntil(NOON.plusSeconds(60)));
        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusSeconds(60)));
    }

    @Test
    void shouldSuspendWhileAPlannedAttemptIsNotDueWhenAnotherTaskFailedUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null,
                retrying(dependingOn(task("flaky")), 2),
                dependingOn(task("broken"))));
        var flaky = planner.start(stepFor(planner, "flaky"));
        var broken = planner.start(stepFor(planner, "broken"));

        planner.record(flaky, retryableFailure("FLAKY", "timed out"));
        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusMillis(50)));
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

        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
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
    void shouldSucceedOnlyTheDueWaitingTaskRunWhenTheExecutionResumes() {
        var revision = revision(
                dependingOn(task("due_wait")),
                task("after_due_wait"),
                dependingOn(task("later_wait")),
                task("after_later_wait"));
        var execution = execution(revision);
        var dueWait = taskRuns.save(waitingRun(execution, "due_wait", 1, "2026-12-05T11:59:00Z"));
        var laterWait = taskRuns.save(waitingRun(execution, "later_wait", 2, "2026-12-05T13:00:00Z"));

        var planner = open(revision, execution, List.of(dueWait, laterWait));

        assertThat(taskIds(planner.ready())).containsExactly("after_due_wait");
        assertThat(taskRuns.onlyRun("due_wait").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("due_wait").outputs())
                .isEqualTo(Map.of("until", "2026-12-05T11:59:00Z"));
        assertThat(taskRuns.onlyRun("later_wait").state()).isEqualTo(TaskRunState.WAITING);
        assertThat(planner.nextWake()).contains(Instant.parse("2026-12-05T13:00:00Z"));
    }

    @Test
    void shouldTreatAWaitingTaskRunWithoutAWakeTimeAsDueWhenTheExecutionResumes() {
        var revision = revision(task("wait"), task("after_wait"));
        var execution = execution(revision);
        var wait = taskRuns.save(TaskRun.create(execution.id(), new TaskId("wait"), NOOP, 1, Map.of())
                .started().waiting(Map.of()));

        var planner = open(revision, execution, List.of(wait));

        assertThat(taskIds(planner.ready())).containsExactly("after_wait");
        assertThat(taskRuns.onlyRun("wait").state()).isEqualTo(TaskRunState.SUCCESS);
    }

    @Test
    void shouldPlanTheNextAttemptOfTheSameTaskRunWhenARetryableFailureHasAttemptsLeft() {
        var planner = open(revision(retrying(task("flaky"), 3)));
        var flaky = planner.start(stepFor(planner, "flaky"));

        planner.record(flaky, retryableFailure("FLAKY", "timed out"));

        var taskRun = taskRuns.onlyRun("flaky");
        assertThat(taskRun.state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(taskRun.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode, Attempt::earliestStartAt)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "FLAKY", null),
                        tuple(2, AttemptState.PENDING, null, NOON.plusMillis(50)));
    }

    @Test
    void shouldStartThePlannedAttemptOnlyOnceItsEarliestStartTimeIsReached() {
        var planner = open(revision(retrying(task("flaky"), 3)));
        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "timed out"));
        assertThat(planner.ready()).isEmpty();
        assertThat(planner.nextWake()).contains(NOON.plusMillis(50));

        now = NOON.plusMillis(50);
        var retry = planner.start(stepFor(planner, "flaky"));

        assertThat(retry.taskRun().id()).isEqualTo(taskRuns.onlyRun("flaky").id());
        assertThat(taskRuns.onlyRun("flaky").attempts())
                .extracting(Attempt::number, Attempt::state)
                .containsExactly(tuple(1, AttemptState.FAILED), tuple(2, AttemptState.RUNNING));
    }

    @Test
    void shouldKeepTheInputsOutputsAndErrorOfEachAttempt() {
        var planner = open(revision(retrying(task("flaky"), 2)));
        planner.record(planner.start(stepFor(planner, "flaky")),
                new Outcome.Failed("FLAKY", "timed out", Map.of("page", 1), true));
        now = NOON.plusMillis(50);

        planner.record(planner.start(stepFor(planner, "flaky")),
                new Outcome.Succeeded(Map.of("rows", 2), Map.of("page", 2)));

        var flaky = taskRuns.onlyRun("flaky");
        assertThat(flaky.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(flaky.outputs()).isEqualTo(Map.of("rows", 2));
        assertThat(flaky.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::inputs, Attempt::outputs, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, Map.of("page", 1), Map.of(), "FLAKY"),
                        tuple(2, AttemptState.SUCCESS, Map.of("page", 2), Map.of("rows", 2), null));
    }

    @Test
    void shouldStartTheDependentsOfARetriedTaskOnlyAfterItsLastAttempt() {
        var planner = open(revision(retrying(task("flaky"), 2), task("after_flaky")));
        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "timed out"));
        now = NOON.plusMillis(50);
        assertThat(taskIds(planner.ready())).containsExactly("flaky");

        planner.record(planner.start(stepFor(planner, "flaky")), succeeded(Map.of()));

        assertThat(taskIds(planner.ready())).containsExactly("after_flaky");
    }

    @Test
    void shouldEndATaskRunForGoodWhenItsFailureIsNotRetryable() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, retrying(task("broken"), 3)));

        planner.record(planner.start(stepFor(planner, "broken")), failed("BOOM", "it broke"));

        var broken = taskRuns.onlyRun("broken");
        assertThat(broken.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(broken.attempts()).extracting(Attempt::state).containsExactly(AttemptState.FAILED);
        assertThat(planner.nextWake()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("broken", 1, 3)));
    }

    @Test
    void shouldEndATaskRunForGoodWhenItsLastAttemptFails() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, retrying(task("flaky"), 2)));
        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "first"));
        now = NOON.plusMillis(50);

        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "second"));

        var flaky = taskRuns.onlyRun("flaky");
        assertThat(flaky.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(flaky.errorMessage()).isEqualTo("second");
        assertThat(flaky.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorMessage)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "first"),
                        tuple(2, AttemptState.FAILED, "second"));
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldNotTripFailFastOnAnAttemptThatWillBeRetried() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                retrying(dependingOn(task("flaky")), 2),
                dependingOn(task("other")),
                task("after_other")));
        var flaky = planner.start(stepFor(planner, "flaky"));
        var other = planner.start(stepFor(planner, "other"));

        planner.record(flaky, retryableFailure("FLAKY", "timed out"));
        planner.record(other, succeeded(Map.of()));

        assertThat(taskIds(planner.ready())).containsExactly("after_other");
    }

    @Test
    void shouldTripFailFastOnlyOnACrashOrAFailureThatIsNotRetried() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, retrying(task("flaky"), 2)));

        var first = planner.start(stepFor(planner, "flaky"));

        assertThat(first.tripsFailFast(failed("BOOM", "it broke"))).isTrue();
        assertThat(first.tripsFailFast(new Outcome.Crashed(new IllegalStateException("kaput")))).isTrue();
        assertThat(first.tripsFailFast(retryableFailure("FLAKY", "timed out"))).isFalse();
        assertThat(first.tripsFailFast(succeeded(Map.of()))).isFalse();
        assertThat(first.tripsFailFast(new Outcome.WaitUntil(NOON))).isFalse();
    }

    @Test
    void shouldTripFailFastOnARetryableFailureOfTheLastAttempt() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, retrying(task("flaky"), 2)));
        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "timed out"));
        now = NOON.plusMillis(50);

        var last = planner.start(stepFor(planner, "flaky"));

        assertThat(last.tripsFailFast(retryableFailure("FLAKY", "timed out"))).isTrue();
    }

    @Test
    void shouldNotTripFailFastOnAFailureOfATaskThatAllowsFailure() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, allowingFailure(task("optional"))));

        var optional = planner.start(stepFor(planner, "optional"));

        assertThat(optional.tripsFailFast(failed("BOOM", "it broke"))).isFalse();
    }

    @Test
    void shouldNotTripFailFastUnderContinue() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, task("broken")));

        var broken = planner.start(stepFor(planner, "broken"));

        assertThat(broken.tripsFailFast(failed("BOOM", "it broke"))).isFalse();
    }

    @Test
    void shouldCancelATaskRunInFlightThatFailsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("slow")),
                dependingOn(task("broken"))));
        var slow = planner.start(stepFor(planner, "slow"));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(broken, failed("BOOM", "it broke"));

        planner.record(slow, failed("INTERRUPTED", "Task was interrupted"));

        var cancelled = taskRuns.onlyRun("slow");
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(cancelled.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(1, AttemptState.FAILED, "INTERRUPTED"));
    }

    @Test
    void shouldKeepTheSuccessOfATaskRunInFlightThatSucceedsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("slow")),
                dependingOn(task("broken"))));
        var slow = planner.start(stepFor(planner, "slow"));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(broken, failed("BOOM", "it broke"));

        planner.record(slow, succeeded(Map.of("n", 1)));

        assertThat(taskRuns.onlyRun("slow").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("slow").outputs()).isEqualTo(Map.of("n", 1));
    }

    @Test
    void shouldCancelAPlannedAttemptWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                retrying(dependingOn(task("flaky")), 2),
                dependingOn(task("broken"))));
        var flaky = planner.start(stepFor(planner, "flaky"));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(flaky, retryableFailure("FLAKY", "timed out"));

        planner.record(broken, failed("BOOM", "it broke"));

        var cancelled = taskRuns.onlyRun("flaky");
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(cancelled.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(1, AttemptState.FAILED, "FLAKY"));
        assertThat(planner.nextWake()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
    }

    @Test
    void shouldSkipTheTasksDownstreamOfAPlannedAttemptCancelledWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                retrying(dependingOn(task("flaky")), 2),
                task("after_flaky"),
                dependingOn(task("broken"))));
        var flaky = planner.start(stepFor(planner, "flaky"));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(flaky, retryableFailure("FLAKY", "timed out"));

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(taskRuns.onlyRun("after_flaky").state()).isEqualTo(TaskRunState.SKIPPED);
    }

    @Test
    void shouldCancelAWaitingTaskRunWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("wait")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "wait")), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        planner.record(broken, failed("BOOM", "it broke"));

        var cancelled = taskRuns.onlyRun("wait");
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(cancelled.attempts())
                .extracting(Attempt::number, Attempt::state)
                .containsExactly(tuple(1, AttemptState.SUCCESS));
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldCancelATaskRunThatWaitsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("wait")),
                dependingOn(task("broken"))));
        var wait = planner.start(stepFor(planner, "wait"));
        planner.record(planner.start(stepFor(planner, "broken")), failed("BOOM", "it broke"));

        planner.record(wait, new Outcome.WaitUntil(NOON.plusSeconds(60)));

        var cancelled = taskRuns.onlyRun("wait");
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldCancelRatherThanRetryATaskRunWhoseAttemptFailsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                retrying(dependingOn(task("flaky")), 2),
                dependingOn(task("broken"))));
        var flaky = planner.start(stepFor(planner, "flaky"));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(broken, failed("BOOM", "it broke"));

        planner.record(flaky, retryableFailure("FLAKY", "timed out"));

        var ended = taskRuns.onlyRun("flaky");
        assertThat(ended.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(ended.errorCode()).isEqualTo("CANCELLED");
        assertThat(ended.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(1, AttemptState.FAILED, "FLAKY"));
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldSuspendUntilThePlannedAttemptIsDueWhenNothingElseCanRun() {
        var planner = open(revision(retrying(task("flaky"), 2), task("after_flaky")));

        planner.record(planner.start(stepFor(planner, "flaky")), retryableFailure("FLAKY", "timed out"));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusMillis(50)));
    }

    @Test
    void shouldWakeAtTheEarliestOfTheWakeTimesAndPlannedAttempts() {
        var planner = open(revision(
                dependingOn(task("wait")),
                retrying(dependingOn(task("flaky")), 2)));
        var wait = planner.start(stepFor(planner, "wait"));
        var flaky = planner.start(stepFor(planner, "flaky"));

        planner.record(wait, new Outcome.WaitUntil(NOON.plusSeconds(60)));
        planner.record(flaky, retryableFailure("FLAKY", "timed out"));

        assertThat(planner.nextWake()).contains(NOON.plusMillis(50));
    }

    @Test
    void shouldHoldBackAPlannedAttemptUntilItIsDueWhenTheExecutionResumes() {
        var revision = revision(retrying(task("flaky"), 2), task("after_flaky"));
        var execution = execution(revision);
        var flaky = taskRuns.save(plannedRetry(execution, NOON.plusSeconds(60)));

        var planner = open(revision, execution, List.of(flaky));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.nextWake()).contains(NOON.plusSeconds(60));
    }

    @Test
    void shouldStartThePlannedAttemptOfTheSameTaskRunWhenTheExecutionResumes() {
        var revision = revision(retrying(task("flaky"), 2), task("after_flaky"));
        var execution = execution(revision);
        var flaky = taskRuns.save(plannedRetry(execution, NOON));

        var planner = open(revision, execution, List.of(flaky));

        var retry = planner.start(stepFor(planner, "flaky"));

        assertThat(retry.taskRun().id()).isEqualTo(flaky.id());
        assertThat(retry.taskRun().latestAttemptNumber()).isEqualTo(2);
    }

    @Test
    void shouldNotRerunAFailedTaskWhenTheExecutionResumes() {
        var revision = revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("broken")),
                task("after_broken"),
                dependingOn(task("other")));
        var execution = execution(revision);
        var broken = taskRuns.save(startedRun(execution, "broken", 1).failed("BOOM", "it broke"));
        var other = taskRuns.save(startedRun(execution, "other", 2).succeeded(Map.of()));

        var planner = open(revision, execution, List.of(broken, other));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("broken", 1, 1)));
        assertThat(taskRuns.onlyRun("broken")).isEqualTo(broken);
    }

    @Test
    void shouldSkipOnlyTheDownstreamTasksWithoutATaskRunWhenTheExecutionResumes() {
        var revision = revision(ErrorHandling.CONTINUE, null,
                dependingOn(task("broken")),
                task("after_broken"),
                task("after_after_broken"),
                dependingOn(task("other")));
        var execution = execution(revision);
        var broken = taskRuns.save(startedRun(execution, "broken", 1).failed("BOOM", "it broke"));
        var afterBroken = taskRuns.save(skippedRun(execution, "after_broken", 2));

        var planner = open(revision, execution, List.of(broken, afterBroken));

        assertThat(taskRuns.onlyRun("after_broken")).isEqualTo(afterBroken);
        assertThat(taskRuns.onlyRun("after_after_broken").state()).isEqualTo(TaskRunState.SKIPPED);
        assertThat(taskRuns.onlyRun("after_after_broken").sequence()).isEqualTo(3);
        assertThat(taskIds(planner.ready())).containsExactly("other");
    }

    @Test
    void shouldStartNothingNewWhenTheExecutionResumesAfterATaskFailedUnderFailFast() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("broken")),
                dependingOn(task("other")));
        var execution = execution(revision);
        var broken = taskRuns.save(startedRun(execution, "broken", 1).failed("BOOM", "it broke"));

        var planner = open(revision, execution, List.of(broken));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
    }

    @Test
    void shouldNeverNameACancelledTaskRunWhenTheExecutionResumesAfterFailFastTripped() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("slow")),
                dependingOn(task("broken")));
        var execution = execution(revision);
        var slow = taskRuns.save(startedRun(execution, "slow", 1).cancelled("Cancelled: Task broken failed: it broke"));
        var broken = taskRuns.save(startedRun(execution, "broken", 2).failed("BOOM", "it broke"));

        var planner = open(revision, execution, List.of(slow, broken));

        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
    }

    @Test
    void shouldNameTheChildWhoseErrorAForEachTookWhenTheForEachFailedBeforeTheExecutionResumed() {
        var revision = revision(ErrorHandling.CONTINUE, null,
                task("charge_all"),
                dependingOn(task("cool_down")));
        var execution = execution(revision);
        var chargeAll = startedRun(execution, "charge_all", 1);
        var rows = List.of(
                taskRuns.save(chargeAll.failed("HTTP_402", "Child charge of Iteration 1 failed: card declined")),
                taskRuns.save(forEachChildRun(execution, chargeAll, "charge", 0, 2, "acme")
                        .started().succeeded(Map.of())),
                taskRuns.save(forEachChildRun(execution, chargeAll, "charge", 1, 3, "globex")
                        .started().failed("HTTP_402", "card declined")),
                taskRuns.save(waitingRun(execution, "cool_down", 4, NOON.toString())));

        var planner = open(revision, execution, rows);

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("charge", 1, 1)));
    }

    @Test
    void shouldTakeUpOnlyTheLatestTaskRunOfATaskWhenTheExecutionResumes() {
        var revision = revision(task("flaky"), task("after_flaky"));
        var execution = execution(revision);
        var earlier = taskRuns.save(startedRun(execution, "flaky", 1).failed("FLAKY", "timed out"));
        var latest = taskRuns.save(startedRun(execution, "flaky", 2).succeeded(Map.of("n", 1)));

        var planner = open(revision, execution, List.of(earlier, latest));

        assertThat(taskIds(planner.ready())).containsExactly("after_flaky");
    }

    @Test
    void shouldNotRerunASkippedTaskWhenTheExecutionResumes() {
        var revision = revision(
                dependingOn(task("skipped")),
                task("after_skipped"),
                dependingOn(task("other")));
        var execution = execution(revision);
        var skipped = taskRuns.save(skippedRun(execution, "skipped", 1));

        var planner = open(revision, execution, List.of(skipped));

        assertThat(taskIds(planner.ready())).containsExactly("other");
        assertThat(taskRuns.onlyRun("skipped")).isEqualTo(skipped);
    }

    @Test
    void shouldCloseATaskRunLeftRunningByAStoppedWorkerAsWorkerLost() {
        var revision = revision(ErrorHandling.CONTINUE, null, task("lost"), task("after_lost"));
        var execution = execution(revision);
        var lost = taskRuns.save(startedRun(execution, "lost", 1));

        var planner = open(revision, execution, List.of(lost));

        var closed = taskRuns.onlyRun("lost");
        assertThat(closed.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(closed.errorCode()).isEqualTo("WORKER_LOST");
        assertThat(closed.errorMessage()).isEqualTo("Task run was running on a worker that stopped");
        assertThat(closed.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(1, AttemptState.FAILED, "WORKER_LOST"));
        assertThat(planner.ready()).isEmpty();
        assertThat(planner.nextWake()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("lost", 1, 1)));
    }

    @Test
    void shouldRetryATaskRunLeftRunningByAStoppedWorkerAsItsNextAttempt() {
        var revision = revision(retrying(task("lost"), 2), task("after_lost"));
        var execution = execution(revision);
        var lost = taskRuns.save(startedRun(execution, "lost", 1));

        var planner = open(revision, execution, List.of(lost));

        var planned = taskRuns.onlyRun("lost");
        assertThat(planned.state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(planned.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode, Attempt::earliestStartAt)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "WORKER_LOST", null),
                        tuple(2, AttemptState.PENDING, null, NOON.plusMillis(50)));
        assertThat(planner.ready()).isEmpty();
        assertThat(planner.nextWake()).contains(NOON.plusMillis(50));
    }

    @Test
    void shouldEndATaskRunForGoodWhenItsLastAttemptWasLeftRunningByAStoppedWorker() {
        var revision = revision(ErrorHandling.CONTINUE, null, retrying(task("flaky"), 2));
        var execution = execution(revision);
        var flaky = taskRuns.save(plannedRetry(execution, NOON).started());

        var planner = open(revision, execution, List.of(flaky));

        var ended = taskRuns.onlyRun("flaky");
        assertThat(ended.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(ended.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, "FLAKY"),
                        tuple(2, AttemptState.FAILED, "WORKER_LOST"));
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldCancelPlannedAttemptsWhenATaskRunLeftRunningByAStoppedWorkerTripsFailFast() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("lost")),
                retrying(dependingOn(task("flaky")), 2));
        var execution = execution(revision);
        var lost = taskRuns.save(startedRun(execution, "lost", 1));
        var flaky = taskRuns.save(startedRun(execution, "flaky", 2)
                .attemptFailed("FLAKY", "timed out").nextAttemptPlanned(NOON.plusSeconds(60)));

        var planner = open(revision, execution, List.of(lost, flaky));

        assertThat(taskRuns.onlyRun("flaky").errorCode()).isEqualTo("CANCELLED");
        assertThat(planner.ready()).isEmpty();
        assertThat(planner.nextWake()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(
                new Verdict.Failed("Task lost failed: Task run was running on a worker that stopped",
                        cause("lost", 1, 1)));
    }

    @Test
    void shouldNotSkipATaskRunLeftRunningByAStoppedWorkerWhenFailFastTripsOnResume() {
        var revision = revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("broken")),
                dependingOn(task("lost")),
                dependingOn(task("other")));
        var execution = execution(revision);
        var broken = taskRuns.save(startedRun(execution, "broken", 1).failed("BOOM", "it broke"));
        var lost = taskRuns.save(startedRun(execution, "lost", 2));

        open(revision, execution, List.of(broken, lost));

        assertThat(taskRuns.onlyRun("lost").errorCode()).isEqualTo("WORKER_LOST");
        assertThat(taskRuns.onlyRun("other").state()).isEqualTo(TaskRunState.SKIPPED);
    }

    @Test
    void shouldSaveAPendingChildTaskRunPerChildWithItsParentAndIterationWhenATaskSpawnsChildren() {
        var planner = open(revision(task("loop")));
        var loop = planner.start(stepFor(planner, "loop"));

        planner.record(loop, forEach(1, List.of("a", "b"), task("fetch"), task("log_item")));

        assertThat(taskRuns.childRuns())
                .extracting(TaskRun::taskId, TaskRun::parentTaskRunId, TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple(new TaskId("fetch"), loop.taskRun().id(), 0, TaskRunState.PENDING),
                        tuple(new TaskId("log_item"), loop.taskRun().id(), 0, TaskRunState.PENDING),
                        tuple(new TaskId("fetch"), loop.taskRun().id(), 1, TaskRunState.PENDING),
                        tuple(new TaskId("log_item"), loop.taskRun().id(), 1, TaskRunState.PENDING));
        assertThat(taskRuns.childRuns().getLast().childTask())
                .isEqualTo(new ChildTask(task("log_item"), Map.of("value", "b", "index", 1)));
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
    }

    @Test
    void shouldStartTheNextChildOfAnIterationOnlyAfterThePreviousOneSucceeded() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a"), task("fetch"), task("log_item")));

        assertThat(childSteps(planner.ready())).containsExactly("fetch/0");
        var fetch = planner.start(childStepFor(planner, "fetch", 0));
        assertThat(planner.ready()).isEmpty();

        planner.record(fetch, succeeded(Map.of("status", 200)));

        assertThat(childSteps(planner.ready())).containsExactly("log_item/0");
        assertThat(planner.start(childStepFor(planner, "log_item", 0)).context().contextOverrides())
                .isEqualTo(Map.of("value", "a", "index", 0));
    }

    @Test
    void shouldEndAForEachOnceItsChildrenSucceededWithTheirOutputsByIterationForItsDependents() {
        var planner = open(revision(task("loop"), task("after_loop")));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of("a", "b"), task("log_item")));
        planner.record(planner.start(childStepFor(planner, "log_item", 0)), succeeded(Map.of("message", "a")));

        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(childSteps(planner.ready())).containsExactly("log_item/1");
        planner.record(planner.start(childStepFor(planner, "log_item", 1)), succeeded(Map.of("message", "b")));

        var loopOutputs = Map.of("log_item", List.of(Map.of("message", "a"), Map.of("message", "b")));
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("loop").outputs()).isEqualTo(loopOutputs);
        assertThat(planner.start(stepFor(planner, "after_loop")).context().previousOutputs())
                .containsEntry("loop", loopOutputs);
    }

    @Test
    void shouldEndAnIfOrASwitchWithTheOutputsOfTheChildrenOfTheBranchTakenByChildId() {
        var planner = open(revision(task("check")));
        planner.record(planner.start(stepFor(planner, "check")), branch(task("fetch"), task("log")));

        assertThat(childSteps(planner.ready())).containsExactly("fetch/null");
        planner.record(planner.start(childStepFor(planner, "fetch", null)), succeeded(Map.of("status", 200)));
        planner.record(planner.start(childStepFor(planner, "log", null)), succeeded(Map.of()));

        assertThat(taskRuns.onlyRun("check").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("check").outputs())
                .isEqualTo(Map.of("fetch", Map.of("status", 200), "log", Map.of()));
    }

    @Test
    void shouldEndAForEachOverNoValuesAtOnceWithNoOutputs() {
        var planner = open(revision(task("loop"), task("after_loop")));

        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of(), task("log_item")));

        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(taskRuns.onlyRun("loop").outputs()).isEmpty();
        assertThat(taskIds(planner.ready())).containsExactly("after_loop");
    }

    @Test
    void shouldKeepAtMostItsConcurrencyOfIterationsOfAForEachInFlight() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(2, List.of("a", "b", "c"), task("fetch"), task("log_item")));

        assertThat(childSteps(planner.ready())).containsExactly("fetch/0", "fetch/1");
        var fetchA = planner.start(childStepFor(planner, "fetch", 0));
        planner.start(childStepFor(planner, "fetch", 1));
        planner.record(fetchA, succeeded(Map.of()));

        assertThat(childSteps(planner.ready())).containsExactly("log_item/0");
        planner.record(planner.start(childStepFor(planner, "log_item", 0)), succeeded(Map.of()));

        assertThat(childSteps(planner.ready())).containsExactly("fetch/2");
    }

    @Test
    void shouldProduceTheSameForEachOutputsForAnyConcurrency() {
        var outputs = Map.of("loop", Map.of("log_item", List.of(
                Map.of("message", "a"), Map.of("message", "b"), Map.of("message", "c"))));

        assertThat(forEachOutputs(1)).isEqualTo(outputs);
        assertThat(forEachOutputs(3)).isEqualTo(outputs);
    }

    @Test
    void shouldNestTheOutputsOfAForEachInsideAForEach() {
        var planner = open(revision(task("outer")));
        planner.record(planner.start(stepFor(planner, "outer")), forEach(1, List.of("x", "y"), task("inner")));

        for (var ready = planner.ready(); !ready.isEmpty(); ready = planner.ready()) {
            var started = planner.start(ready.getFirst());
            var value = started.context().contextOverrides().get("value");
            planner.record(started, started.task().id().value().equals("inner")
                    ? forEach(1, List.of(value + "0", value + "1", value + "2"), task("log_item"))
                    : succeeded(Map.of("message", value)));
        }

        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("outer", Map.of("inner", List.of(
                Map.of("log_item", List.of(Map.of("message", "x0"), Map.of("message", "x1"), Map.of("message", "x2"))),
                Map.of("log_item", List.of(Map.of("message", "y0"), Map.of("message", "y1"), Map.of("message", "y2"))))))));
    }

    @Test
    void shouldSkipTheRestOfTheIterationOfAFailedChildAndFailItsParentOnceItsChildrenSettled() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, task("loop"), task("after_loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a", "b"), task("fetch"), task("log_item")));

        planner.record(planner.start(childStepFor(planner, "fetch", 0)), failed("BOOM", "it broke"));

        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(childSteps(planner.ready())).containsExactly("fetch/1");
        planner.record(planner.start(childStepFor(planner, "fetch", 1)), succeeded(Map.of()));
        planner.record(planner.start(childStepFor(planner, "log_item", 1)), succeeded(Map.of()));

        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple("fetch", 0, TaskRunState.FAILED),
                        tuple("log_item", 0, TaskRunState.SKIPPED),
                        tuple("fetch", 1, TaskRunState.SUCCESS),
                        tuple("log_item", 1, TaskRunState.SUCCESS));
        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(loop.errorCode()).isEqualTo("BOOM");
        assertThat(loop.errorMessage()).isEqualTo("Child fetch of Iteration 0 failed: it broke");
        assertThat(taskRuns.onlyRun("after_loop").state()).isEqualTo(TaskRunState.SKIPPED);
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("fetch", 1, 1)));
    }

    @Test
    void shouldEndAFailedForEachWithNullInItsOutputsAtTheIterationWhoseChildFailed() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a", "b", "c"), task("fetch"), task("log_item")));

        for (var ready = planner.ready(); !ready.isEmpty(); ready = planner.ready()) {
            var started = planner.start(ready.getFirst());
            var value = started.context().contextOverrides().get("value");
            planner.record(started, value.equals("b") ? failed("BOOM", "it broke") : succeeded(Map.of("message", value)));
        }

        assertThat(taskRuns.childRuns())
                .filteredOn(child -> child.iteration() == 1)
                .extracting(TaskRun::state)
                .containsExactly(TaskRunState.FAILED, TaskRunState.SKIPPED);
        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(loop.outputs()).isEqualTo(Map.of(
                "fetch", Arrays.asList(Map.of("message", "a"), null, Map.of("message", "c")),
                "log_item", Arrays.asList(Map.of("message", "a"), null, Map.of("message", "c"))));
    }

    @Test
    void shouldFailAParentWithTheErrorOfAChildWhoseOwnFailureHasCodeCancelled() {
        var planner = open(revision(ErrorHandling.CONTINUE, null, task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of("a"), task("fetch")));

        planner.record(planner.start(childStepFor(planner, "fetch", 0)), failed("CANCELLED", "the remote job was cancelled"));

        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.errorCode()).isEqualTo("CANCELLED");
        assertThat(loop.errorMessage()).isEqualTo("Child fetch of Iteration 0 failed: the remote job was cancelled");
    }

    @Test
    void shouldTripFailFastAndCancelTheChildTaskRunInFlightInAnotherIterationWhenAChildFails() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, task("loop"), task("after_loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(2, List.of("a", "b", "c"), task("fetch"), task("log_item")));
        var inFlight = planner.start(childStepFor(planner, "fetch", 0));
        var broken = planner.start(childStepFor(planner, "fetch", 1));
        assertThat(broken.tripsFailFast(failed("BOOM", "it broke"))).isTrue();

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(planner.failFastTripped()).isTrue();
        assertThat(planner.ready()).isEmpty();
        planner.record(inFlight, failed("INTERRUPTED", "Task was interrupted"));

        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state, TaskRun::errorCode)
                .containsExactly(
                        tuple("fetch", 0, TaskRunState.FAILED, "CANCELLED"),
                        tuple("log_item", 0, TaskRunState.SKIPPED, null),
                        tuple("fetch", 1, TaskRunState.FAILED, "BOOM"),
                        tuple("log_item", 1, TaskRunState.SKIPPED, null),
                        tuple("fetch", 2, TaskRunState.SKIPPED, null),
                        tuple("log_item", 2, TaskRunState.SKIPPED, null));
        assertThat(taskRuns.childRuns().getFirst().errorMessage())
                .isEqualTo("Cancelled: Task loop failed: Child fetch of Iteration 1 failed: it broke");
        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.errorCode()).isEqualTo("BOOM");
        assertThat(loop.errorMessage()).isEqualTo("Child fetch of Iteration 1 failed: it broke");
        assertThat(taskRuns.onlyRun("after_loop").state()).isEqualTo(TaskRunState.SKIPPED);
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task loop failed: Child fetch of Iteration 1 failed: it broke",
                        cause("fetch", 1, 1)));
    }

    @Test
    void shouldNameAFailingChildTaskRunWithItsOwnTaskIdAndASingleAttempt() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a"), retrying(task("fetch"), 3)));

        planner.record(planner.start(childStepFor(planner, "fetch", 0)), retryableFailure("HTTP_500", "it broke"));

        assertThat(planner.verdict()).isEqualTo(new Verdict.Failed(
                "Task loop failed: Child fetch of Iteration 0 failed: it broke", cause("fetch", 1, 1)));
    }

    @Test
    void shouldTripFailFastAtOnceWhenAChildNestedInAForEachFails() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, task("outer")));
        planner.record(planner.start(stepFor(planner, "outer")), forEach(1, List.of("x"), task("inner")));
        planner.record(planner.start(childStepFor(planner, "inner", 0)), forEach(2, List.of("y", "z"), task("log_item")));
        var inFlight = planner.start(childStepFor(planner, "log_item", 1));

        planner.record(planner.start(childStepFor(planner, "log_item", 0)), failed("BOOM", "it broke"));

        assertThat(planner.failFastTripped()).isTrue();
        planner.record(inFlight, failed("INTERRUPTED", "Task was interrupted"));
        assertThat(taskRuns.onlyRun("outer").errorMessage())
                .isEqualTo("Child inner of Iteration 0 failed: Child log_item of Iteration 0 failed: it broke");
        assertThat(planner.verdict()).isEqualTo(new Verdict.Failed(
                "Task outer failed: Child inner of Iteration 0 failed: Child log_item of Iteration 0 failed: it broke",
                cause("log_item", 1, 1)));
    }

    @Test
    void shouldStartTheDependentsWithoutTrippingFailFastWhenAChildOfAParentThatAllowsFailureFails() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, allowingFailure(task("loop")), task("after_loop")));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(2, List.of("a", "b"), task("fetch")));
        var broken = planner.start(childStepFor(planner, "fetch", 0));
        var other = planner.start(childStepFor(planner, "fetch", 1));
        assertThat(broken.tripsFailFast(failed("BOOM", "it broke"))).isFalse();

        planner.record(broken, failed("BOOM", "it broke"));
        planner.record(other, succeeded(Map.of()));

        assertThat(planner.failFastTripped()).isFalse();
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.FAILED);
        planner.record(planner.start(stepFor(planner, "after_loop")), succeeded(Map.of("n", 1)));
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("after_loop", Map.of("n", 1))));
    }

    @Test
    void shouldNotTripFailFastWhenAChildNestedInAParentThatAllowsFailureFails() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null, allowingFailure(task("outer"))));
        planner.record(planner.start(stepFor(planner, "outer")), forEach(1, List.of("x"), task("inner")));
        planner.record(planner.start(childStepFor(planner, "inner", 0)), forEach(1, List.of("y"), task("log_item")));
        var broken = planner.start(childStepFor(planner, "log_item", 0));
        assertThat(broken.tripsFailFast(failed("BOOM", "it broke"))).isFalse();

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(planner.failFastTripped()).isFalse();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of()));
    }

    @Test
    void shouldHoldBackOnlyTheLaterChildrenOfItsIterationWhileAChildTaskRunWaits() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a", "b", "c"), task("pause"), task("log_item")));
        planner.record(planner.start(childStepFor(planner, "pause", 0)), succeeded(Map.of()));
        planner.record(planner.start(childStepFor(planner, "log_item", 0)), succeeded(Map.of("message", "a")));

        planner.record(planner.start(childStepFor(planner, "pause", 1)), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        assertThat(childSteps(planner.ready())).containsExactly("pause/2");
        planner.record(planner.start(childStepFor(planner, "pause", 2)), succeeded(Map.of()));
        planner.record(planner.start(childStepFor(planner, "log_item", 2)), succeeded(Map.of("message", "c")));
        assertThat(planner.ready()).isEmpty();
        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple("pause", 0, TaskRunState.SUCCESS),
                        tuple("log_item", 0, TaskRunState.SUCCESS),
                        tuple("pause", 1, TaskRunState.WAITING),
                        tuple("log_item", 1, TaskRunState.PENDING),
                        tuple("pause", 2, TaskRunState.SUCCESS),
                        tuple("log_item", 2, TaskRunState.SUCCESS));
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);

        now = NOON.plusSeconds(60);
        planner.record(planner.start(childStepFor(planner, "log_item", 1)), succeeded(Map.of("message", "b")));

        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(loop.outputs()).isEqualTo(Map.of(
                "pause", List.of(Map.of(), Map.of("until", "2026-12-05T12:01:00Z"), Map.of()),
                "log_item", List.of(Map.of("message", "a"), Map.of("message", "b"), Map.of("message", "c"))));
    }

    @Test
    void shouldKeepAtMostItsConcurrencyOfIterationsOfAForEachInFlightWhenAWaitingChildTaskRunWakes() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a", "b"), task("pause"), task("log_item")));
        planner.record(planner.start(childStepFor(planner, "pause", 0)), new Outcome.WaitUntil(NOON.plusSeconds(60)));
        var pauseB = planner.start(childStepFor(planner, "pause", 1));

        now = NOON.plusSeconds(60);

        assertThat(planner.ready()).isEmpty();
        planner.record(pauseB, succeeded(Map.of()));
        assertThat(childSteps(planner.ready())).containsExactly("log_item/0");
    }

    @Test
    void shouldStartAnotherIterationWhileEverythingNestedUnderTheFirstWaits() {
        var planner = open(revision(task("regions")));
        planner.record(planner.start(stepFor(planner, "regions")),
                forEach(1, List.of("eu", "us"), task("countries")));
        planner.record(planner.start(childStepFor(planner, "countries", 0)),
                forEach(1, List.of("fr"), task("orders")));
        planner.record(planner.start(childStepFor(planner, "orders", 0)),
                forEach(1, List.of("order-1"), task("pause"), task("notify")));

        planner.record(planner.start(childStepFor(planner, "pause", 0)), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        assertThat(childSteps(planner.ready())).containsExactly("countries/1");
    }

    @Test
    void shouldKeepAnIterationInFlightWhileTheChildrenOfItsNestedForEachAreAboutToStart() {
        var planner = open(revision(task("regions")));
        planner.record(planner.start(stepFor(planner, "regions")),
                forEach(1, List.of("eu", "us"), task("orders")));

        planner.record(planner.start(childStepFor(planner, "orders", 0)),
                forEach(1, List.of("order-1"), task("notify")));

        assertThat(childSteps(planner.ready())).containsExactly("notify/0");
    }

    @Test
    void shouldHoldBackTheRestOfItsBranchAndNothingOutsideItWhileAChildTaskRunWaits() {
        var planner = open(revision(task("check"), task("after_check"), dependingOn(task("other"))));
        planner.record(planner.start(stepFor(planner, "check")), branch(task("pause"), task("log")));

        planner.record(planner.start(childStepFor(planner, "pause", null)), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        assertThat(taskIds(planner.ready())).containsExactly("other");
        planner.record(planner.start(stepFor(planner, "other")), succeeded(Map.of()));
        assertThat(planner.ready()).isEmpty();
        assertThat(taskRuns.onlyRun("check").state()).isEqualTo(TaskRunState.RUNNING);

        now = NOON.plusSeconds(60);
        planner.record(planner.start(childStepFor(planner, "log", null)), succeeded(Map.of()));

        assertThat(taskRuns.onlyRun("check").outputs())
                .isEqualTo(Map.of("pause", Map.of("until", "2026-12-05T12:01:00Z"), "log", Map.of()));
        assertThat(taskIds(planner.ready())).containsExactly("after_check");
    }

    @Test
    void shouldSuspendWithItsParentRunningWhenNothingButAWaitingChildTaskRunIsLeft() {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a"), task("pause"), task("log_item")));

        planner.record(planner.start(childStepFor(planner, "pause", 0)), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusSeconds(60)));
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(taskRuns.onlyRun("pause").state()).isEqualTo(TaskRunState.WAITING);
    }

    @Test
    void shouldFinishTheIterationOfAWaitingChildTaskRunOnceItIsDueAfterTheExecutionResumes() {
        var revision = revision(task("loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var rows = List.of(loop,
                taskRuns.save(forEachChildRun(execution, loop, "pause", 0, 2, "a").started()
                        .waiting(Map.of("until", "2026-12-05T12:01:00Z"))),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 0, 3, "a")));

        var planner = open(revision, execution, rows);

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Suspended(NOON.plusSeconds(60)));
        now = NOON.plusSeconds(60);
        planner.record(planner.start(childStepFor(planner, "log_item", 0)), succeeded(Map.of("message", "a")));

        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("loop", Map.of(
                "pause", List.of(Map.of("until", "2026-12-05T12:01:00Z")),
                "log_item", List.of(Map.of("message", "a"))))));
    }

    @Test
    void shouldSkipThePendingChildrenAndCancelTheChildInFlightAndThenItsParentWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("loop")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of("a", "b"), task("log_item")));
        var inFlight = planner.start(childStepFor(planner, "log_item", 0));

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
        planner.record(inFlight, failed("INTERRUPTED", "Task was interrupted"));

        assertThat(taskRuns.childRuns())
                .extracting(TaskRun::iteration, TaskRun::state, TaskRun::errorCode)
                .containsExactly(tuple(0, TaskRunState.FAILED, "CANCELLED"), tuple(1, TaskRunState.SKIPPED, null));
        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(loop.errorCode()).isEqualTo("CANCELLED");
        assertThat(loop.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
    }

    @Test
    void shouldEndACancelledParentWithTheOutputsOfItsChildrenThatSucceeded() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("loop")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of("a", "b"), task("log_item")));
        planner.record(planner.start(childStepFor(planner, "log_item", 0)), succeeded(Map.of("message", "a")));
        var inFlight = planner.start(childStepFor(planner, "log_item", 1));
        planner.record(broken, failed("BOOM", "it broke"));

        planner.record(inFlight, failed("INTERRUPTED", "Task was interrupted"));

        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.errorCode()).isEqualTo("CANCELLED");
        assertThat(loop.outputs()).isEqualTo(Map.of("log_item", Arrays.asList(Map.of("message", "a"), null)));
    }

    @Test
    void shouldCancelAParentAtOnceWhenFailFastTripsWithNoneOfItsChildrenInFlight() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("loop")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "loop")), forEach(1, List.of("a", "b"), task("log_item")));

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(taskRuns.childRuns()).extracting(TaskRun::state)
                .containsExactly(TaskRunState.SKIPPED, TaskRunState.SKIPPED);
        assertThat(taskRuns.onlyRun("loop").errorCode()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldCancelRatherThanSpawnChildrenWhenATaskRunInFlightSpawnsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("loop")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        var loop = planner.start(stepFor(planner, "loop"));

        planner.record(broken, failed("BOOM", "it broke"));
        planner.record(loop, forEach(1, List.of("a", "b"), task("log_item")));

        assertThat(taskRuns.childRuns()).isEmpty();
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.FAILED);
        assertThat(taskRuns.onlyRun("loop").errorCode()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldCancelAChildTaskRunThatWaitsAfterFailFastTripped() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("check")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "check")), branch(task("pause")));
        var pause = planner.start(childStepFor(planner, "pause", null));
        planner.record(broken, failed("BOOM", "it broke"));

        planner.record(pause, new Outcome.WaitUntil(NOON.plusSeconds(60)));

        var cancelled = taskRuns.childRuns().getFirst();
        assertThat(cancelled.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(cancelled.errorCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.errorMessage()).isEqualTo("Cancelled: Task broken failed: it broke");
        assertThat(cancelled.attempts())
                .extracting(Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(AttemptState.FAILED, "CANCELLED"));
        assertThat(taskRuns.onlyRun("check").errorCode()).isEqualTo("CANCELLED");
        assertThat(planner.nextWake()).isEmpty();
    }

    @Test
    void shouldCancelAWaitingChildTaskRunAndThenItsParentWhenFailFastTrips() {
        var planner = open(revision(ErrorHandling.FAIL_FAST, null,
                dependingOn(task("loop")),
                dependingOn(task("broken"))));
        var broken = planner.start(stepFor(planner, "broken"));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(1, List.of("a"), task("pause"), task("log_item")));
        planner.record(planner.start(childStepFor(planner, "pause", 0)), new Outcome.WaitUntil(NOON.plusSeconds(60)));

        planner.record(broken, failed("BOOM", "it broke"));

        assertThat(taskRuns.childRuns())
                .extracting(TaskRun::state, TaskRun::errorCode, TaskRun::errorMessage)
                .containsExactly(
                        tuple(TaskRunState.FAILED, "CANCELLED", "Cancelled: Task broken failed: it broke"),
                        tuple(TaskRunState.SKIPPED, null, null));
        var loop = taskRuns.onlyRun("loop");
        assertThat(loop.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(loop.errorCode()).isEqualTo("CANCELLED");
        assertThat(planner.nextWake()).isEmpty();
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("Task broken failed: it broke", cause("broken", 1, 1)));
    }

    @Test
    void shouldRunOnlyTheRemainingIterationsOfAForEachWhenTheExecutionResumes() {
        var revision = revision(task("loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var values = List.of("a", "b", "c", "d", "e");
        var rows = new ArrayList<>(List.of(loop));
        for (int index = 0; index < values.size(); index++) {
            var child = forEachChildRun(execution, loop, "log_item", index, index + 2, values.get(index));
            rows.add(taskRuns.save(index < 2 ? child.started().succeeded(Map.of("message", values.get(index))) : child));
        }

        var planner = open(revision, execution, rows);
        var resumed = new ArrayList<Integer>();
        for (var ready = planner.ready(); !ready.isEmpty(); ready = planner.ready()) {
            var started = planner.start(ready.getFirst());
            resumed.add(started.taskRun().iteration());
            planner.record(started, succeeded(Map.of("message", started.context().contextOverrides().get("value"))));
        }

        assertThat(resumed).containsExactly(2, 3, 4);
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("loop", Map.of("log_item", List.of(
                Map.of("message", "a"), Map.of("message", "b"), Map.of("message", "c"),
                Map.of("message", "d"), Map.of("message", "e"))))));
    }

    @Test
    void shouldKeepAtMostItsConcurrencyOfIterationsOfAForEachInFlightWhenTheExecutionResumes() {
        var revision = revision(task("loop"));
        var execution = execution(revision);
        var interrupted = open(revision, execution, List.of());
        interrupted.record(interrupted.start(stepFor(interrupted, "loop")),
                forEach(2, List.of("a", "b", "c", "d"), task("log_item")));
        interrupted.record(interrupted.start(childStepFor(interrupted, "log_item", 0)), succeeded(Map.of()));

        var planner = open(revision, execution, taskRuns.findByExecutionIdOrderBySequence(execution.id()));

        assertThat(childSteps(planner.ready())).containsExactly("log_item/1", "log_item/2");
    }

    @Test
    void shouldKeepAParentAndAChildThatHaveChildTaskRunsRunningWhenTheExecutionResumes() {
        var revision = revision(task("outer"));
        var execution = execution(revision);
        var outer = taskRuns.save(startedRun(execution, "outer", 1));
        var inner = taskRuns.save(forEachChildRun(execution, outer, "inner", 0, 2, "x").started());
        var rows = List.of(outer, inner,
                taskRuns.save(forEachChildRun(execution, inner, "log_item", 0, 3, "x0").started()
                        .succeeded(Map.of("message", "x0"))),
                taskRuns.save(forEachChildRun(execution, inner, "log_item", 1, 4, "x1")));

        var planner = open(revision, execution, rows);

        assertThat(List.of(taskRuns.onlyRun("outer"), taskRuns.onlyRun("inner")))
                .extracting(TaskRun::state, TaskRun::errorCode)
                .containsOnly(tuple(TaskRunState.RUNNING, null));
        planner.record(planner.start(childStepFor(planner, "log_item", 1)), succeeded(Map.of("message", "x1")));

        assertThat(planner.ready()).isEmpty();
        assertThat(planner.verdict()).isEqualTo(new Verdict.Succeeded(Map.of("outer", Map.of("inner", List.of(
                Map.of("log_item", List.of(Map.of("message", "x0"), Map.of("message", "x1"))))))));
    }

    @Test
    void shouldCloseAChildTaskRunLeftRunningByAStoppedWorkerAsWorkerLostWithoutRetrying() {
        var revision = revision(ErrorHandling.CONTINUE, null, task("loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var rows = List.of(loop,
                taskRuns.save(forEachChildRun(execution, loop, "fetch", 0, 2, "a").started()),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 0, 3, "a")),
                taskRuns.save(forEachChildRun(execution, loop, "fetch", 1, 4, "b")),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 1, 5, "b")));

        var planner = open(revision, execution, rows);

        var lost = taskRuns.childRuns().getFirst();
        assertThat(lost.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(lost.errorCode()).isEqualTo("WORKER_LOST");
        assertThat(lost.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::errorCode)
                .containsExactly(tuple(1, AttemptState.FAILED, "WORKER_LOST"));
        assertThat(planner.nextWake()).isEmpty();
        assertThat(taskRuns.onlyRun("loop").state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(childSteps(planner.ready())).containsExactly("fetch/1");
        planner.record(planner.start(childStepFor(planner, "fetch", 1)), succeeded(Map.of()));
        planner.record(planner.start(childStepFor(planner, "log_item", 1)), succeeded(Map.of()));

        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple("fetch", 0, TaskRunState.FAILED),
                        tuple("log_item", 0, TaskRunState.SKIPPED),
                        tuple("fetch", 1, TaskRunState.SUCCESS),
                        tuple("log_item", 1, TaskRunState.SUCCESS));
        var ended = taskRuns.onlyRun("loop");
        assertThat(ended.state()).isEqualTo(TaskRunState.FAILED);
        assertThat(ended.errorCode()).isEqualTo("WORKER_LOST");
        assertThat(ended.errorMessage())
                .isEqualTo("Child fetch of Iteration 0 failed: Task run was running on a worker that stopped");
        assertThat(planner.verdict())
                .isEqualTo(new Verdict.Failed("One or more tasks failed", cause("fetch", 1, 1)));
    }

    @Test
    void shouldNotStartTheRestOfTheIterationOfAChildThatFailedBeforeTheExecutionResumed() {
        var revision = revision(ErrorHandling.CONTINUE, null, task("loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var rows = List.of(loop,
                taskRuns.save(forEachChildRun(execution, loop, "fetch", 0, 2, "a").started().failed("BOOM", "it broke")),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 0, 3, "a")),
                taskRuns.save(forEachChildRun(execution, loop, "fetch", 1, 4, "b")),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 1, 5, "b")));

        var planner = open(revision, execution, rows);

        assertThat(childSteps(planner.ready())).containsExactly("fetch/1");
        assertThat(taskRuns.childRuns())
                .extracting(child -> child.taskId().value(), TaskRun::iteration, TaskRun::state)
                .containsExactly(
                        tuple("fetch", 0, TaskRunState.FAILED),
                        tuple("log_item", 0, TaskRunState.SKIPPED),
                        tuple("fetch", 1, TaskRunState.PENDING),
                        tuple("log_item", 1, TaskRunState.PENDING));
    }

    @Test
    void shouldEndAParentWhoseChildrenHadAllSettledWhenTheExecutionResumes() {
        var revision = revision(task("loop"), task("after_loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var rows = List.of(loop,
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 0, 2, "a").started()
                        .succeeded(Map.of("message", "a"))),
                taskRuns.save(forEachChildRun(execution, loop, "log_item", 1, 3, "b").started()
                        .succeeded(Map.of("message", "b"))));

        var planner = open(revision, execution, rows);

        var ended = taskRuns.onlyRun("loop");
        assertThat(ended.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(ended.outputs())
                .isEqualTo(Map.of("log_item", List.of(Map.of("message", "a"), Map.of("message", "b"))));
        assertThat(taskIds(planner.ready())).containsExactly("after_loop");
    }

    @Test
    void shouldRunTheRestOfTheBranchOfAnIfOrASwitchWhenTheExecutionResumes() {
        var revision = revision(task("check"));
        var execution = execution(revision);
        var check = taskRuns.save(startedRun(execution, "check", 1));
        var rows = List.of(check,
                taskRuns.save(branchChildRun(execution, check, "fetch", 2).started().succeeded(Map.of("status", 200))),
                taskRuns.save(branchChildRun(execution, check, "log", 3)));

        var planner = open(revision, execution, rows);
        planner.record(planner.start(childStepFor(planner, "log", null)), succeeded(Map.of()));

        var ended = taskRuns.onlyRun("check");
        assertThat(ended.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(ended.outputs()).isEqualTo(Map.of("fetch", Map.of("status", 200), "log", Map.of()));
        assertThat(taskRuns.onlyRun("fetch").attempts()).hasSize(1);
    }

    @Test
    void shouldCloseAParentAsWorkerLostWhenItsChildTaskRunsDoNotCarryTheirTask() {
        var revision = revision(ErrorHandling.CONTINUE, null, task("loop"));
        var execution = execution(revision);
        var loop = taskRuns.save(startedRun(execution, "loop", 1));
        var child = forEachChildRun(execution, loop, "log_item", 0, 2, "a").started();
        var savedBeforeV6 = taskRuns.save(new TaskRun(child.id(), child.executionId(), child.taskId(),
                child.taskType(), child.parentTaskRunId(), child.iteration(), null, null, child.sequence(),
                child.state(), child.inputs(), child.outputs(), null, null, child.startedAt(), null,
                child.createdAt(), child.attempts()));

        var planner = open(revision, execution, List.of(loop, savedBeforeV6));

        assertThat(taskRuns.onlyRun("loop").errorCode()).isEqualTo("WORKER_LOST");
        assertThat(planner.ready()).isEmpty();
    }

    @Test
    void shouldCloseAForEachAsWorkerLostWhenItsWorkerStoppedWhileSavingItsChildTaskRuns() {
        var revision = revision(task("loop"));
        var execution = execution(revision);
        var interrupted = open(revision, execution, List.of());
        var loop = interrupted.start(stepFor(interrupted, "loop"));
        taskRuns.stopWorkerOnSaving("log_item", TaskRunState.PENDING);
        assertThatThrownBy(() -> interrupted.record(loop, forEach(1, List.of("a", "b"), task("fetch"), task("log_item"))))
                .isInstanceOf(InMemoryTaskRunRepository.WorkerStopped.class);

        open(revision, execution, taskRuns.findByExecutionIdOrderBySequence(execution.id()));

        assertThat(taskRuns.childRuns()).isEmpty();
        assertThat(taskRuns.onlyRun("loop").errorCode()).isEqualTo("WORKER_LOST");
    }

    /** Runs a ForEach over a, b and c, recording the Child task runs started together latest first. */
    private Map<String, Object> forEachOutputs(int concurrency) {
        var planner = open(revision(task("loop")));
        planner.record(planner.start(stepFor(planner, "loop")),
                forEach(concurrency, List.of("a", "b", "c"), task("log_item")));
        for (var ready = planner.ready(); !ready.isEmpty(); ready = planner.ready()) {
            ready.stream().map(planner::start).toList().reversed().forEach(started ->
                    planner.record(started, succeeded(Map.of("message", started.context().contextOverrides().get("value")))));
        }
        return ((Verdict.Succeeded) planner.verdict()).outputs();
    }

    /** What a ForEach over {@code values} spawns: one Iteration per value, each running {@code children} in order. */
    private static Outcome forEach(Integer concurrency, List<?> values, TaskDefinition... children) {
        var spawned = new ArrayList<ScheduledStep>();
        for (int index = 0; index < values.size(); index++) {
            for (var child : children) {
                spawned.add(ScheduledStep.child(child, null, index, Map.of("value", values.get(index), "index", index)));
            }
        }
        return new Outcome.Spawned(spawned, concurrency);
    }

    /** What an If or a Switch spawns for the branch it takes. */
    private static Outcome branch(TaskDefinition... children) {
        return new Outcome.Spawned(Arrays.stream(children)
                .map(child -> ScheduledStep.child(child, null, null, Map.of()))
                .toList(), null);
    }

    private static List<String> childSteps(List<ScheduledStep> steps) {
        return steps.stream()
                .filter(step -> !step.isRoot())
                .map(step -> step.taskDef().id().value() + "/" + step.iteration())
                .toList();
    }

    private static ScheduledStep childStepFor(ExecutionPlanner planner, String taskId, Integer iteration) {
        return planner.ready().stream()
                .filter(step -> !step.isRoot())
                .filter(step -> step.taskDef().id().value().equals(taskId))
                .filter(step -> Objects.equals(step.iteration(), iteration))
                .findFirst()
                .orElseThrow(() -> new AssertionError(taskId + " of Iteration " + iteration + " is not ready"));
    }

    private static TaskRun plannedRetry(Execution execution, Instant earliestStart) {
        return TaskRun.create(execution.id(), new TaskId("flaky"), NOOP, 1, Map.of())
                .started().attemptFailed("FLAKY", "timed out").nextAttemptPlanned(earliestStart);
    }

    private static ScheduledStep stepFor(ExecutionPlanner planner, String taskId) {
        return planner.ready().stream()
                .filter(step -> step.taskDef().id().value().equals(taskId))
                .findFirst()
                .orElseThrow(() -> new AssertionError(taskId + " is not ready"));
    }

    private static TaskRun waitingRun(Execution execution, String taskId, int sequence, String until) {
        return startedRun(execution, taskId, sequence).waiting(Map.of("until", until));
    }

    private static TaskRun startedRun(Execution execution, String taskId, int sequence) {
        return TaskRun.create(execution.id(), new TaskId(taskId), NOOP, sequence, Map.of()).started();
    }

    private static TaskRun skippedRun(Execution execution, String taskId, int sequence) {
        return TaskRun.create(execution.id(), new TaskId(taskId), NOOP, sequence, Map.of()).skipped();
    }

    /** A PENDING Child task run of {@code parent}, in the ForEach Iteration over {@code value}. */
    private static TaskRun forEachChildRun(Execution execution, TaskRun parent, String taskId, int iteration,
                                        int sequence, Object value) {
        return TaskRun.createChild(execution.id(), parent.id(), iteration, sequence,
                new ChildTask(task(taskId), Map.of("value", value, "index", iteration)));
    }

    /** A PENDING Child task run of {@code parent}, in the branch an If or a Switch took. */
    private static TaskRun branchChildRun(Execution execution, TaskRun parent, String taskId, int sequence) {
        return TaskRun.createChild(execution.id(), parent.id(), null, sequence, new ChildTask(task(taskId), Map.of()));
    }

    private ExecutionPlanner open(WorkflowRevision revision) {
        return open(revision, execution(revision), List.of());
    }

    private ExecutionPlanner open(WorkflowRevision revision, Execution execution, List<TaskRun> rows) {
        var planner = new ExecutionPlanner(taskRuns, TaskRunSequence.after(rows), () -> now);
        planner.open(execution, revision, rows);
        return planner;
    }

    private static FailureCause cause(String taskId, int attempt, int maxAttempts) {
        return new FailureCause(new TaskId(taskId), attempt, maxAttempts);
    }

    private static Outcome succeeded(Map<String, Object> outputs) {
        return new Outcome.Succeeded(outputs, Map.of());
    }

    private static Outcome failed(String code, String message) {
        return new Outcome.Failed(code, message, Map.of(), false);
    }

    private static Outcome retryableFailure(String code, String message) {
        return new Outcome.Failed(code, message, Map.of(), true);
    }

    private static List<String> taskIds(List<ScheduledStep> steps) {
        return steps.stream().map(step -> step.taskDef().id().value()).toList();
    }
}
