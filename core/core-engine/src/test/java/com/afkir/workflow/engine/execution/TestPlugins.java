package com.afkir.workflow.engine.execution;

import com.afkir.workflow.plugin.error.NonRetryableException;
import com.afkir.workflow.plugin.error.RetryableException;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.RunnableTask;
import com.afkir.workflow.plugin.task.TaskOutput;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class TestPlugins {

    private TestPlugins() {
    }

    @Plugin(id = "test.FailingPlugin", version = "1.0.0")
    static final class FailingPlugin implements RunnableTask<FailingPlugin.Input, FailingPlugin.Out> {
        public record Input(String failOn, String value) {}
        public record Out(String value) implements TaskOutput {}

        @Override
        public Out run(RunContext<Input> ctx) {
            if (ctx.input().failOn() != null && ctx.input().failOn().equals(ctx.input().value())) {
                throw new NonRetryableException("BOOM", "Fail requested for value=" + ctx.input().value());
            }
            return new Out(ctx.input().value());
        }
    }

    @Plugin(id = "test.SlowSucceedPlugin", version = "1.0.0")
    static final class SlowSucceedPlugin implements RunnableTask<SlowSucceedPlugin.Input, SlowSucceedPlugin.Out> {
        private final AtomicInteger active = new AtomicInteger();
        private final AtomicInteger peak = new AtomicInteger();
        private final AtomicInteger total = new AtomicInteger();
        private final Map<String, Integer> runsByTask = new ConcurrentHashMap<>();

        public record Input(int durationMs) {}
        public record Out(int durationMs) implements TaskOutput {}

        int peakActive() { return peak.get(); }
        int totalRuns() { return total.get(); }
        Map<String, Integer> runsByTask() { return Map.copyOf(runsByTask); }

        @Override
        public Out run(RunContext<Input> ctx) throws InterruptedException {
            runsByTask.merge(ctx.execution().taskId(), 1, Integer::sum);
            int now = active.incrementAndGet();
            peak.updateAndGet(p -> Math.max(p, now));
            try {
                Thread.sleep(ctx.input().durationMs());
                total.incrementAndGet();
                return new Out(ctx.input().durationMs());
            } finally {
                active.decrementAndGet();
            }
        }
    }

    /** Throws an Error, which the task executor does not turn into a failure. */
    @Plugin(id = "test.ThrowingPlugin", version = "1.0.0")
    static final class ThrowingPlugin implements RunnableTask<ThrowingPlugin.Input, ThrowingPlugin.Out> {
        public record Input() {}
        public record Out() implements TaskOutput {}

        static final class PluginBug extends Error {
            PluginBug(String message) { super(message); }
        }

        @Override
        public Out run(RunContext<Input> ctx) {
            throw new PluginBug("kaput");
        }
    }

    /** Fails with a retryable error on its first run, then throws an Error. */
    @Plugin(id = "test.CrashesOnRetryPlugin", version = "1.0.0")
    static final class CrashesOnRetryPlugin implements RunnableTask<CrashesOnRetryPlugin.Input, CrashesOnRetryPlugin.Out> {
        private final AtomicInteger runs = new AtomicInteger();

        public record Input() {}
        public record Out() implements TaskOutput {}

        @Override
        public Out run(RunContext<Input> ctx) {
            if (runs.incrementAndGet() == 1) {
                throw new RetryableException("FLAKY", "First run failed");
            }
            throw new ThrowingPlugin.PluginBug("kaput on retry");
        }
    }

    /** Fails with a retryable error on its first {@code failures} runs, then succeeds. */
    @Plugin(id = "test.FlakyPlugin", version = "1.0.0")
    static final class FlakyPlugin implements RunnableTask<FlakyPlugin.Input, FlakyPlugin.Out> {
        private final AtomicInteger runs = new AtomicInteger();
        private final int failures;

        FlakyPlugin(int failures) {
            this.failures = failures;
        }

        public record Input() {}
        public record Out(int run) implements TaskOutput {}

        @Override
        public Out run(RunContext<Input> ctx) {
            int run = runs.incrementAndGet();
            if (run <= failures) {
                throw new RetryableException("FLAKY", "Run " + run + " failed");
            }
            return new Out(run);
        }
    }
}
