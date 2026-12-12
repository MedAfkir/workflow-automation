package com.afkir.workflow.plugin.builtin.task;

import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.RunnableTask;
import com.afkir.workflow.plugin.task.TaskOutput;
import com.afkir.workflow.plugin.meta.Example;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.meta.PropertyDoc;
import jakarta.validation.constraints.NotBlank;
import org.springframework.stereotype.Component;

@Plugin(
        id = "io.workflowplatform.builtin.Log",
        version = "1.0.0",
        title = "Log",
        description = "Writes a message to the Execution's logs, at the level you choose.",
        examples = @Example(title = "Log at two levels", code = """
                namespace: demo
                key: log-levels
                tasks:
                  - id: started
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Execution {{ execution.id }} started"
                  - id: low_disk
                    type: io.workflowplatform.builtin.Log
                    config:
                      message: "Disk almost full"
                      level: WARN
                """)
)
@Component
public class Log implements RunnableTask<Log.Input, Log.Output> {

    public record Input(
            @PropertyDoc(description = "The message to write.")
            @NotBlank
            String message,
            @PropertyDoc(description = "The level to write it at.", defaultValue = "INFO")
            Level level
    ) {
        public Input {
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("message is required");
            }
            if (level == null) level = Level.INFO;
        }
    }

    public record Output(
            @PropertyDoc(description = "The message as written, with its expressions resolved.")
            String logged
    ) implements TaskOutput {
    }

    public enum Level {TRACE, DEBUG, INFO, WARN, ERROR}

    @Override
    public Output run(RunContext<Input> ctx) {
        var msg = ctx.input().message();
        var logger = ctx.logger();
        switch (ctx.input().level()) {
            case TRACE -> logger.trace(msg);
            case DEBUG -> logger.debug(msg);
            case INFO -> logger.info(msg);
            case WARN -> logger.warn(msg);
            case ERROR -> logger.error(msg);
        }
        return new Output(msg);
    }
}
