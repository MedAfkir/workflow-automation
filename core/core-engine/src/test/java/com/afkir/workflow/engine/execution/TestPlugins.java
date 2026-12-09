package com.afkir.workflow.engine.execution;

import com.afkir.workflow.plugin.error.NonRetryableException;
import com.afkir.workflow.plugin.error.RetryableException;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.runtime.RunContext;
import com.afkir.workflow.plugin.task.RunnableTask;
import com.afkir.workflow.plugin.task.TaskOutput;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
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

    /**
     * Blocks until its thread is interrupted, unless its value is {@code failOn}: then it fails
     * at once. It counts {@link #started()} down once it blocks and {@link #interrupted()} down
     * when it is interrupted.
     */
    @Plugin(id = "test.BlocksUntilInterruptedPlugin", version = "1.0.0")
    static final class BlocksUntilInterruptedPlugin
            implements RunnableTask<BlocksUntilInterruptedPlugin.Input, BlocksUntilInterruptedPlugin.Out> {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch interrupted = new CountDownLatch(1);

        public record Input(String failOn, String value) {}
        public record Out() implements TaskOutput {}

        CountDownLatch started() { return started; }

        CountDownLatch interrupted() { return interrupted; }

        @Override
        public Out run(RunContext<Input> ctx) throws InterruptedException {
            if (ctx.input().failOn() != null && ctx.input().failOn().equals(ctx.input().value())) {
                throw new NonRetryableException("BOOM", "Fail requested for value=" + ctx.input().value());
            }
            started.countDown();
            try {
                new CountDownLatch(1).await();
                throw new IllegalStateException("unreachable");
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw e;
            }
        }
    }

    /** Fails once {@link #release()} opens; until then it waits, and ends if its thread is interrupted. */
    @Plugin(id = "test.FailsWhenReleasedPlugin", version = "1.0.0")
    static final class FailsWhenReleasedPlugin
            implements RunnableTask<FailsWhenReleasedPlugin.Input, FailsWhenReleasedPlugin.Out> {
        private final CountDownLatch release = new CountDownLatch(1);

        public record Input() {}
        public record Out() implements TaskOutput {}

        CountDownLatch release() { return release; }

        @Override
        public Out run(RunContext<Input> ctx) throws InterruptedException {
            release.await();
            throw new NonRetryableException("BOOM", "Released to fail");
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

    /** Returns what an Http Task returns for {@code 204 No Content}: a status and a null body. */
    @Plugin(id = "test.NoContentPlugin", version = "1.0.0")
    static final class NoContentPlugin implements RunnableTask<NoContentPlugin.Input, NoContentPlugin.Out> {
        public record Input() {}
        public record Out(int status, String body) implements TaskOutput {}

        @Override
        public Out run(RunContext<Input> ctx) {
            return new Out(204, null);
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
