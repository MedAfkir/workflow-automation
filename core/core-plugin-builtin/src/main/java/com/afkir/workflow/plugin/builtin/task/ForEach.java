package com.afkir.workflow.plugin.builtin.task;

import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.FlowableResult;
import com.afkir.workflow.plugin.task.FlowableTask;
import com.afkir.workflow.plugin.task.SubTaskDefinition;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Plugin(
        id = "io.workflowplatform.builtin.ForEach",
        version = "2.0.0",
        title = "For each",
        description = "Runs its `tasks` once for each of its `values`, in an Iteration of its own. Within an "
                + "Iteration the Tasks run in the order declared, and their expressions read the value as "
                + "`{{ value }}` and its position, from 0, as `{{ index }}`. Iterations run one at a time unless "
                + "`concurrency` lets more run together. The ForEach fails when one of its Tasks fails in any "
                + "Iteration.",
        outputs = ForEach.Output.class,
        examples = @Example(title = "Greet each name, two at a time", code = """
                namespace: demo
                key: greet-each
                tasks:
                  - id: each_name
                    type: io.workflowplatform.builtin.ForEach
                    config:
                      values:
                        - Ada
                        - Grace
                        - Linus
                      concurrency: 2
                      tasks:
                        - id: greet
                          type: io.workflowplatform.builtin.Log
                          config:
                            message: "{{ index }}: Hello {{ value }}!"
                  - id: summary
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Greeted {{ outputs.each_name.greet | length }} names"
                """)
)
@Component
public class ForEach implements FlowableTask<ForEach.Input> {

    public record Input(
            @PropertyDoc(description = "The values to iterate over, written as a list: an expression in place "
                    + "of the whole list renders to text, which is refused.")
            @NotNull
            List<Object> values,
            @PropertyDoc(description = "How many Iterations may run at the same time.", defaultValue = "1")
            Integer concurrency,
            @PropertyDoc(description = "The Tasks each Iteration runs, in order.")
            @NotNull
            List<TaskSpec> tasks
    ) {
    }

    public record TaskSpec(
            @PropertyDoc(description = "The Task's id.")
            String id,
            @PropertyDoc(description = "The plugin that carries the Task out.")
            String type,
            @PropertyDoc(description = "The Task's configuration, as its plugin describes it.")
            Map<String, Object> config
    ) {
    }

    public record Output(
            @JsonAnyGetter
            @PropertyDoc(description = "Under the id of each of its Tasks, a list with one entry per Iteration, "
                    + "in order: that Task's outputs in the Iteration, or null where it did not succeed.")
            Map<String, List<Map<String, Object>>> tasks
    ) {
    }

    @Override
    public FlowableResult evaluate(RunContext<Input> ctx) {
        var input = ctx.input();
        var subTasks = new java.util.ArrayList<SubTaskDefinition>();

        for (int i = 0; i < input.values().size(); i++) {
            var item = input.values().get(i);
            var iterCtx = Map.<String, Object>of("value", item, "index", i);

            for (var spec : input.tasks()) {
                subTasks.add(new SubTaskDefinition(
                        spec.id(),
                        spec.type(),
                        spec.config(),
                        iterCtx
                ));
            }
        }

        var concurrency = input.concurrency() == null ? 1 : input.concurrency();
        return new FlowableResult.SpawnTasks(subTasks, concurrency);
    }

}
