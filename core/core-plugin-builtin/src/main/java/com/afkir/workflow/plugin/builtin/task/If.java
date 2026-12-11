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
import jakarta.validation.constraints.NotBlank;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Plugin(
    id = "io.workflowplatform.builtin.If",
    version = "1.0.0",
    title = "If",
    description = "Runs the Tasks in `then` when `condition` renders to `true`, and those in `else` otherwise. "
        + "The chosen Tasks run in order, as Child task runs of the If, which fails when one of them fails.",
    outputs = If.Output.class,
    examples = @Example(title = "Ask for a review above an amount", code = """
        namespace: demo
        key: large-order
        inputs:
          amount:
            type: number
        tasks:
          - id: check_amount
            type: io.workflowplatform.builtin.If
            config:
              condition: "{{ inputs.amount > 1000 }}"
              then:
                - id: ask_review
                  type: io.workflowplatform.builtin.Log
                  config:
                    message: "Order of {{ inputs.amount }} needs a review"
                    level: WARN
              else:
                - id: approve
                  type: io.workflowplatform.builtin.Log
                  config:
                    message: "Order approved"
        """)
)
@Component
public class If implements FlowableTask<If.Input> {

    public record Input(
        @PropertyDoc(description = "An expression that renders to `true` or `false`, such as "
            + "`{{ inputs.amount > 1000 }}`. Any other text counts as false.")
        @NotBlank
        String condition,
        @PropertyDoc(description = "The Tasks to run, in order, when the condition is true.")
        List<TaskSpec> then,
        
        @JsonProperty("else")
        @PropertyDoc(description = "The Tasks to run, in order, when it is false.")
        List<TaskSpec> elseBranch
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
        @PropertyDoc(description = "Whether the condition was true. Only there when the chosen branch has no "
            + "Tasks.")
        Boolean matched,
        @JsonAnyGetter
        @PropertyDoc(description = "Under the id of each Task of the chosen branch that succeeded, that Task's "
            + "outputs.")
        Map<String, Map<String, Object>> tasks
    ) {}

    @Override
    public FlowableResult evaluate(RunContext<Input> ctx) {
        
        boolean result = Boolean.parseBoolean(ctx.input().condition());

        var branch = result ? ctx.input().then() : ctx.input().elseBranch();
        if (branch == null || branch.isEmpty()) {
            return new FlowableResult.Complete(Map.of("matched", result));
        }

        var subTasks = branch.stream()
            .map(t -> new SubTaskDefinition(t.id(), t.type(), t.config(), Map.of()))
            .toList();

        return new FlowableResult.SpawnTasks(subTasks, null);
    }

}
