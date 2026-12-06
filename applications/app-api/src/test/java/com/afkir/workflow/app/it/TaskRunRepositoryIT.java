package com.afkir.workflow.app.it;

import com.afkir.workflow.domain.execution.Attempt;
import com.afkir.workflow.domain.execution.AttemptState;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionRepository;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@TestPropertySource(properties = {
        "workflow.dispatcher.enabled=false",
        "workflow.trigger.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TaskRunRepositoryIT extends IntegrationTestBase {

    @Autowired TaskRunRepository taskRuns;
    @Autowired ExecutionRepository executions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanup() {
        truncate(jdbc, "task_run_log", "task_run", "execution");
    }

    @Test
    void shouldReadBackEveryAttemptOfARetriedTaskRunInOrder() {
        var execution = executions.save(
                Execution.create(WorkflowId.generate(), UUID.randomUUID(), "MANUAL", null, Map.of()));
        var inputs = Map.<String, Object>of("url", "https://example.org");
        var taskRun = taskRuns.save(
                TaskRun.create(execution.id(), new TaskId("fetch"), "test.Fetch", 1, Map.of()).started());
        taskRun = taskRuns.save(taskRun.withInputs(inputs).attemptFailed("FLAKY", "timed out"));
        taskRun = taskRuns.save(taskRun.started());
        taskRuns.save(taskRun.withInputs(inputs).succeeded(Map.of("status", 200)));

        var read = taskRuns.findByExecutionIdOrderBySequence(execution.id());

        assertThat(read).singleElement().satisfies(fetch -> {
            assertThat(fetch.state()).isEqualTo(TaskRunState.SUCCESS);
            assertThat(fetch.attempts())
                    .extracting(Attempt::number, Attempt::state, Attempt::inputs, Attempt::outputs,
                            Attempt::errorCode, Attempt::errorMessage)
                    .containsExactly(
                            tuple(1, AttemptState.FAILED, inputs, Map.of(), "FLAKY", "timed out"),
                            tuple(2, AttemptState.SUCCESS, inputs, Map.of("status", 200), null, null));
            assertThat(fetch.attempts()).allSatisfy(attempt -> {
                assertThat(attempt.startedAt()).isNotNull();
                assertThat(attempt.endedAt()).isAfterOrEqualTo(attempt.startedAt());
            });
        });
    }

    @Test
    void shouldReadBackAPlannedAttemptWithItsEarliestStartTime() {
        var execution = executions.save(
                Execution.create(WorkflowId.generate(), UUID.randomUUID(), "MANUAL", null, Map.of()));
        var earliestStart = Instant.parse("2026-12-06T12:00:00.050Z");
        var taskRun = taskRuns.save(
                TaskRun.create(execution.id(), new TaskId("fetch"), "test.Fetch", 1, Map.of()).started());
        taskRuns.save(taskRun.attemptFailed("FLAKY", "timed out").nextAttemptPlanned(earliestStart));

        var read = taskRuns.findByExecutionIdOrderBySequence(execution.id());

        assertThat(read).singleElement().satisfies(fetch -> {
            assertThat(fetch.state()).isEqualTo(TaskRunState.RUNNING);
            assertThat(fetch.attempts())
                    .extracting(Attempt::number, Attempt::state, Attempt::earliestStartAt)
                    .containsExactly(
                            tuple(1, AttemptState.FAILED, null),
                            tuple(2, AttemptState.PENDING, earliestStart));
            assertThat(fetch.plannedAttempt()).hasValueSatisfying(
                    planned -> assertThat(planned.startedAt()).isNull());
        });
    }

    @Test
    void shouldForgetThePlannedAttemptOfACancelledTaskRun() {
        var execution = executions.save(
                Execution.create(WorkflowId.generate(), UUID.randomUUID(), "MANUAL", null, Map.of()));
        var taskRun = taskRuns.save(
                TaskRun.create(execution.id(), new TaskId("fetch"), "test.Fetch", 1, Map.of()).started());
        taskRun = taskRuns.save(taskRun.attemptFailed("FLAKY", "timed out")
                .nextAttemptPlanned(Instant.parse("2026-12-06T12:00:00Z")));
        taskRuns.save(taskRun.cancelled("Cancelled: Task broken failed"));

        var read = taskRuns.findByExecutionIdOrderBySequence(execution.id());

        assertThat(read).singleElement().satisfies(fetch -> {
            assertThat(fetch.state()).isEqualTo(TaskRunState.FAILED);
            assertThat(fetch.errorCode()).isEqualTo("CANCELLED");
            assertThat(fetch.attempts())
                    .extracting(Attempt::number, Attempt::state)
                    .containsExactly(tuple(1, AttemptState.FAILED));
        });
    }
}
