package com.afkir.workflow.plugin.builtin.task;

import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.FlowableResult;
import com.afkir.workflow.plugin.task.FlowableTask;
import com.afkir.workflow.plugin.task.SubTaskDefinition;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Plugin(
    id = "io.workflowplatform.builtin.Switch",
    version = "1.0.0",
    title = "Switch",
    description = "Runs the Tasks of the case whose key equals the rendered `value`, or those in `default` when "
        + "no case does: an If with as many branches as you need. The chosen Tasks run in order, as Child task "
        + "runs of the Switch, which fails when one of them fails.",
    outputs = Switch.Output.class,
    examples = @Example(title = "Route a ticket by priority", code = """
        namespace: demo
        key: route-ticket
        inputs:
          priority:
            type: string
        tasks:
          - id: route
            type: io.workflowplatform.builtin.Switch
            config:
              value: "{{ inputs.priority }}"
              cases:
                high:
                  - id: page_on_call
                    type: io.workflowplatform.builtin.Http
                    config:
                      url: https://alerts.example.com/page
                      method: POST
                low:
                  - id: queue
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Queued for later"
              default:
                - id: unknown
                  type: io.workflowplatform.builtin.Log
                  config:
                    message: "Unknown priority {{ inputs.priority }}"
                    level: WARN
        """)
)
@Component
public class Switch implements FlowableTask<Switch.Input> {

    public record Input(
        @PropertyDoc(description = "An expression whose rendered text is compared, exactly, with each case's key.")
        @NotNull
        String value,
        @PropertyDoc(description = "The branches, by key: the Tasks to run, in order, when the value equals the "
            + "key.")
        @NotNull
        Map<String, List<TaskSpec>> cases,
        
        @JsonProperty("default")
        @PropertyDoc(description = "The Tasks to run, in order, when no case matches.")
        List<TaskSpec> defaultBranch
    ) {}

    public record TaskSpec(
        @PropertyDoc(description = "The Task's id.")
        String id,
        @PropertyDoc(description = "The plugin that carries the Task out.")
        String type,
        @PropertyDoc(description = "The Task's configuration, as its plugin describes it.")
        Map<String, Object> config
    ) {}

    public record Output(
        @PropertyDoc(description = "The rendered value. Only there when the chosen branch has no Tasks.")
        String matched,
        @JsonAnyGetter
        @PropertyDoc(description = "Under the id of each Task of the chosen branch that succeeded, that Task's "
            + "outputs.")
        Map<String, Map<String, Object>> tasks
    ) {}

    @Override
    public FlowableResult evaluate(RunContext<Input> ctx) {
        var input = ctx.input();

        String value = input.value();

        List<TaskSpec> branch = null;
        if (value != null && input.cases() != null) {
            branch = input.cases().get(value);
        }
        if (branch == null) {
            branch = input.defaultBranch();
        }

        if (branch == null || branch.isEmpty()) {
            return new FlowableResult.Complete(Map.of("matched", value == null ? "" : value));
        }

        var subTasks = branch.stream()
            .map(t -> new SubTaskDefinition(t.id(), t.type(), t.config(), Map.of()))
            .toList();

        return new FlowableResult.SpawnTasks(subTasks, null);
    }

}
