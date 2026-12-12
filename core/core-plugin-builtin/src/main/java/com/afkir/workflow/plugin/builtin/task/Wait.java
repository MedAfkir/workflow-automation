package com.afkir.workflow.plugin.builtin.task;

import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.FlowableResult;
import com.afkir.workflow.plugin.task.FlowableTask;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Plugin(
        id = "io.workflowplatform.builtin.Wait",
        version = "2.0.0",
        title = "Wait",
        description = "Holds back the Tasks that depend on it for up to 30 days, while the rest of the Execution "
                + "keeps running. Its Task run is Waiting until the wake time; when nothing else is left to run, "
                + "the Execution is suspended and no worker is busy with it.",
        categories = {"orchestration"},
        outputs = Wait.Output.class,
        examples = @Example(title = "Follow up three days later", code = """
                namespace: demo
                key: follow-up
                tasks:
                  - id: welcome
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Welcome email sent"
                  - id: three_days
                    type: io.workflowplatform.builtin.Wait
                    config:
                      duration: P3D
                  - id: follow_up
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Follow-up sent, held back until {{ outputs.three_days.until }}"
                  - id: audit
                    type: io.workflowplatform.builtin.Log
                    dependsOn:
                      - welcome
                    config:
                      message: "Runs right after welcome, without waiting"
                """)
)
@Component
public class Wait implements FlowableTask<Wait.Input> {

    public record Input(
            @PropertyDoc(description = "How long to wait, as an ISO-8601 duration such as PT1H or P1D: more than "
                    + "zero and up to 30 days.")
            @NotNull
            Duration duration
    ) {
        public Input {
            if (duration == null || duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("duration must be positive");
            }
            if (duration.toDays() > 30) {
                throw new IllegalArgumentException(
                        "Wait > 30 days not supported. Use Schedule trigger for longer waits.");
            }
        }
    }

    public record Output(
            @PropertyDoc(description = "The wake time, as an ISO-8601 instant in UTC.")
            Instant until
    ) {
    }

    @Override
    public FlowableResult evaluate(RunContext<Input> ctx) {
        ctx.logger().info("Wait: holding back dependent tasks for {}", ctx.input().duration());
        return new FlowableResult.WaitFor(ctx.input().duration());
    }

}
