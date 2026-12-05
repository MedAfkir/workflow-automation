package com.afkir.workflow.engine.execution;

import com.afkir.workflow.engine.execution.TestPlugins.FailingPlugin;
import com.afkir.workflow.engine.execution.TestPlugins.SlowSucceedPlugin;
import com.afkir.workflow.engine.log.LogSink;
import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.runtime.CancellationToken;
import com.afkir.workflow.engine.runtime.RunContextImpl;
import com.afkir.workflow.plugin.builtin.task.ForEach;
import com.afkir.workflow.plugin.builtin.task.If;
import com.afkir.workflow.plugin.builtin.task.Log;
import com.afkir.workflow.plugin.builtin.task.Sleep;
import com.afkir.workflow.plugin.builtin.task.Wait;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.workflow.WorkflowId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.afkir.workflow.engine.execution.WorkflowFixtures.contextFor;
import static com.afkir.workflow.engine.execution.WorkflowFixtures.task;
import static org.assertj.core.api.Assertions.assertThat;

class StepExecutorTest {

    private InMemoryTaskRunRepository repo;
    private SlowSucceedPlugin slowSucceed;
    private StepExecutor stepExecutor;

    @BeforeEach
    void setUp() {
        
        ObjectMapper mapper = JsonMapper.builder().build();
        var renderer = new IdentityRenderer();
        slowSucceed = new SlowSucceedPlugin();
        var registry = new PluginRegistry(
                List.of(new Log(), new Sleep(), new FailingPlugin(), slowSucceed),
                List.of(new If(), new ForEach(), new Wait())
        );
        var taskExecutor = new TaskExecutor(registry, mapper, renderer,
                ns -> RunContextImpl.noopSecrets(), noopSink());
        var flowableExecutor = new FlowableExecutor(registry, mapper, renderer,
                ns -> RunContextImpl.noopSecrets(), noopSink());
        repo = new InMemoryTaskRunRepository();
        stepExecutor = new StepExecutor(taskExecutor, flowableExecutor, registry, repo);
    }

    @Test
    void foreach_with_concurrency_5_runs_10_sleeps_in_parallel_well_under_serial_time() throws Exception {
        
        int items = 10;
        var values = new java.util.ArrayList<Object>(items);
        for (int i = 0; i < items; i++) values.add(i);

        var foreachStep = task("flowable", "io.workflowplatform.builtin.ForEach", Map.of(
                "values", values,
                "concurrency", 5,
                "tasks", List.of(Map.of(
                        "id", "sleep",
                        "type", "io.workflowplatform.builtin.Sleep",
                        "config", Map.of("duration", "PT1S")
                ))
        ));

        long t0 = System.currentTimeMillis();
        var result = execute(foreachStep);
        long elapsedMs = System.currentTimeMillis() - t0;

        assertThat(result).isInstanceOf(Outcome.Succeeded.class);
        assertThat(elapsedMs)
                .as("10 x 1s sleeps with concurrency=5 should finish in ~2s, well under serial 10s")
                .isLessThan(4_500L)
                .isGreaterThanOrEqualTo(1_500L); 

        var aggregated = ((Outcome.Succeeded) result).outputs();
        assertThat(aggregated).hasSize(items);
        assertThat(aggregated).containsKeys("sleep_0", "sleep_5", "sleep_9");

        long succeededChildren = repo.all().stream()
                .filter(tr -> !tr.isRoot() && tr.state() == TaskRunState.SUCCESS)
                .count();
        assertThat(succeededChildren).isEqualTo(items);
    }

    @Test
    void foreach_parallel_with_one_failing_child_marks_parent_failed() {
        var foreachStep = task("flowable", "io.workflowplatform.builtin.ForEach", Map.of(
                "values", List.of("ok", "boom", "ok"),
                "concurrency", 3,
                "tasks", List.of(Map.of(
                        "id", "child",
                        "type", "test.FailingPlugin",
                        "config", Map.of("failOn", "boom", "value", "{{ value }}")
                ))
        ));

        var result = execute(foreachStep);

        assertThat(result).isInstanceOf(Outcome.Failed.class);
        var fail = (Outcome.Failed) result;
        assertThat(fail.message()).contains("child_1");
    }

    @Test
    void foreach_parallel_caps_active_children_at_concurrency() throws Exception {
        
        int items = 10;
        var values = new java.util.ArrayList<Object>(items);
        for (int i = 0; i < items; i++) values.add(i);

        var foreachStep = task("flowable", "io.workflowplatform.builtin.ForEach", Map.of(
                "values", values,
                "concurrency", 3,
                "tasks", List.of(Map.of(
                        "id", "tracked",
                        "type", "test.SlowSucceedPlugin",
                        "config", Map.of("durationMs", 200)
                ))
        ));

        var result = execute(foreachStep);

        assertThat(result).isInstanceOf(Outcome.Succeeded.class);
        assertThat(slowSucceed.peakActive())
                .as("Semaphore must cap simultaneous children at concurrency")
                .isLessThanOrEqualTo(3);
        assertThat(slowSucceed.totalRuns()).isEqualTo(items);
    }

    @Test
    void shouldRunNoFurtherSequentialChildOnceTheExecutionIsCancelled() {
        var loop = task("flowable", "io.workflowplatform.builtin.ForEach", Map.of(
                "values", List.of("a", "b"),
                "tasks", List.of(Map.of(
                        "id", "log",
                        "type", "io.workflowplatform.builtin.Log",
                        "config", Map.of("message", "{{ value }}")
                ))
        ));
        var cancellation = new CancellationToken();
        cancellation.cancel();

        var result = execute(loop, cancellation);

        assertThat(result).isEqualTo(new Outcome.Failed("CANCELLED", "Execution killed", Map.of()));
        assertThat(repo.all()).filteredOn(taskRun -> !taskRun.isRoot()).isEmpty();
    }

    private static LogSink noopSink() {
        return event -> {  };
    }

    private Outcome execute(TaskDefinition task) {
        return execute(task, new CancellationToken());
    }

    private Outcome execute(TaskDefinition task, CancellationToken cancellation) {
        var execution = Execution.create(WorkflowId.generate(), UUID.randomUUID(),
                "MANUAL", null, Map.of());
        var taskRun = repo.save(TaskRun.create(execution.id(), task.id(), task.type(), 1, Map.of())
                .started());
        var started = new StartedTaskRun(taskRun, task, contextFor(execution, taskRun.id()));
        return stepExecutor.execute(started, TaskRunSequence.after(List.of(taskRun)), cancellation)
                .outcome();
    }
}
