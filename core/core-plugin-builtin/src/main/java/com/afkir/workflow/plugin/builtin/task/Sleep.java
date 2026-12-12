package com.afkir.workflow.plugin.builtin.task;

import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.RunnableTask;
import com.afkir.workflow.plugin.task.TaskOutput;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Plugin(
    id = "io.workflowplatform.builtin.Sleep",
    version = "1.0.0",
    title = "Sleep",
    description = "Pauses the Task run for up to 60 minutes. The Execution keeps its worker while it sleeps: to "
        + "pause for longer, or without keeping a worker, use a Wait.",
    examples = @Example(title = "Leave ten seconds between two calls", code = """
        namespace: demo
        key: start-then-check
        tasks:
          - id: start_job
            type: io.workflowplatform.builtin.Http
            config:
              url: https://api.example.com/jobs
              method: POST
          - id: pause
            type: io.workflowplatform.builtin.Sleep
            config:
              duration: PT10S
          - id: check_job
            type: io.workflowplatform.builtin.Http
            config:
              url: https://api.example.com/jobs/latest
        """)
)
@Component
public class Sleep implements RunnableTask<Sleep.Input, Sleep.Output> {

    public record Input(
        @PropertyDoc(description = "How long to sleep, as an ISO-8601 duration such as PT5S or PT2M: more than "
            + "zero and up to 60 minutes.")
        @NotNull
        Duration duration
    ) {
        public Input {
            if (duration == null || duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("duration must be positive");
            }
            if (duration.toMinutes() > 60) {
                throw new IllegalArgumentException("duration cannot exceed 60 minutes (use a Wait task for longer waits)");
            }
        }
    }

    public record Output(
        @PropertyDoc(description = "How long it slept, in milliseconds, rounded up to a multiple of 100.")
        long sleptMs
    ) implements TaskOutput {}

    @Override
    public Output run(RunContext<Input> ctx) throws InterruptedException {
        var ms = ctx.input().duration().toMillis();
        ctx.logger().info("Sleeping for {} ms", ms);

        long elapsed = 0;
        long step = 100;
        while (elapsed < ms) {
            if (ctx.isCancelled()) {
                ctx.logger().warn("Sleep cancelled after {} ms", elapsed);
                break;
            }
            Thread.sleep(Math.min(step, ms - elapsed));
            elapsed += step;
        }
        return new Output(elapsed);
    }

}
