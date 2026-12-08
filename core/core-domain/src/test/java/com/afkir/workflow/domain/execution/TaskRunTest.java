package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.task.TaskId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TaskRunTest {

    private static final Map<String, Object> UNTIL = Map.of("until", "2026-12-05T12:01:00Z");

    @Test
    void shouldKeepAFailedAttemptAndStartTheNextAttemptOfTheSameTaskRun() {
        var first = newTaskRun().started();

        var second = first.withInputs(Map.of("url", "https://a"))
                .attemptFailed("FLAKY", "timed out")
                .started();

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.state()).isEqualTo(TaskRunState.RUNNING);
        assertThat(second.startedAt()).isEqualTo(first.startedAt());
        assertThat(second.latestAttemptNumber()).isEqualTo(2);
        assertThat(second.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::inputs, Attempt::errorCode)
                .containsExactly(
                        tuple(1, AttemptState.FAILED, Map.of("url", "https://a"), "FLAKY"),
                        tuple(2, AttemptState.RUNNING, Map.of(), null));
    }

    @Test
    void shouldEndTheAttemptOfAWaitAsSucceededWhenItsTaskRunStartsWaiting() {
        var waiting = newTaskRun().started().waiting(UNTIL);

        assertThat(waiting.state()).isEqualTo(TaskRunState.WAITING);
        assertThat(waiting.attempts())
                .extracting(Attempt::number, Attempt::state, Attempt::outputs)
                .containsExactly(tuple(1, AttemptState.SUCCESS, UNTIL));
    }

    @Test
    void shouldLeaveTheAttemptsOfAWaitingTaskRunUnchangedWhenItWakes() {
        var waiting = newTaskRun().started().waiting(UNTIL);

        var woken = waiting.succeeded(UNTIL);

        assertThat(woken.state()).isEqualTo(TaskRunState.SUCCESS);
        assertThat(woken.attempts()).isEqualTo(waiting.attempts());
    }

    @Test
    void shouldKeepTheOutputsGivenToARunningTaskRunOnItAndItsAttemptWhenItFails() {
        Map<String, Object> outputs = Map.of("fetch", List.of(Map.of("status", 200)));

        var failed = newTaskRun().started().withOutputs(outputs).failed("BOOM", "it broke");

        assertThat(failed.outputs()).isEqualTo(outputs);
        assertThat(failed.attempts())
                .extracting(Attempt::state, Attempt::outputs)
                .containsExactly(tuple(AttemptState.FAILED, outputs));
    }

    @Test
    void shouldTellACancelledTaskRunFromOneThatFailed() {
        assertThat(newTaskRun().started().cancelled("Cancelled: Task broken failed: it broke").isCancelled()).isTrue();
        assertThat(newTaskRun().started().failed("BOOM", "it broke").isCancelled()).isFalse();
    }

    private static TaskRun newTaskRun() {
        return TaskRun.create(ExecutionId.generate(), new TaskId("fetch"), "test.Fetch", 1, Map.of());
    }
}
