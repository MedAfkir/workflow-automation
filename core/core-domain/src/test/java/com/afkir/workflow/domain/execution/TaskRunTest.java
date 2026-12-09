package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.task.TaskId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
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

    @Test
    void shouldKeepANullValueInTheInputsAndOutputsOfASavedTaskRunAndItsAttempts() {
        var at = Instant.parse("2026-12-05T12:00:00Z");
        var inputs = new LinkedHashMap<String, Object>();
        inputs.put("url", "https://a");
        inputs.put("body", null);
        var outputs = new LinkedHashMap<String, Object>();
        outputs.put("status", 204);
        outputs.put("body", null);

        var saved = new TaskRun(UUID.randomUUID(), ExecutionId.generate(), new TaskId("call"), "test.Http",
                null, null, null, null,
                1, TaskRunState.SUCCESS,
                inputs, outputs, null, null,
                at, at, at,
                List.of(new Attempt(1, AttemptState.SUCCESS, inputs, outputs, null, null, null, at, at)));

        assertThat(saved.inputs()).containsExactly(entry("url", "https://a"), entry("body", null));
        assertThat(saved.outputs()).containsExactly(entry("status", 204), entry("body", null));
        var attempt = saved.attempts().getFirst();
        assertThat(attempt.inputs()).containsExactly(entry("url", "https://a"), entry("body", null));
        assertThat(attempt.outputs()).containsExactly(entry("status", 204), entry("body", null));
    }

    private static TaskRun newTaskRun() {
        return TaskRun.create(ExecutionId.generate(), new TaskId("fetch"), "test.Fetch", 1, Map.of());
    }
}
