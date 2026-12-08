package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.ChildTask;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.FailureCause;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.execution.TaskRunState;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps the record of the Task runs of one Execution and works out what runs next and how the
 * Execution ends. It writes every Task run: RUNNING in {@link #start}, how its Attempt ended
 * in {@link #record}, and, for a Waiting one, SUCCESS in {@link #ready} once its wake time has
 * been reached. In {@link #open} it ends the Attempt of a Task run that a stopped worker left
 * RUNNING. When an Attempt fails and the Task's retry policy allows another, it plans the next
 * Attempt of the same Task run, which {@link #ready} offers again once its earliest start time
 * has been reached. A failure counts unless its Task, or the Flowable task it propagates to,
 * allows failure: one that counts saves every Task downstream of it, transitively, as SKIPPED,
 * while one that does not count lets its dependents run and does not fail the Execution. Under
 * FAIL_FAST, the first failure that counts trips it: nothing new starts, every Task not started
 * yet is saved as SKIPPED, and every Waiting Task run, and every Task run still in flight that
 * then fails, Waits or spawns children, is saved as a Cancelled task run.
 *
 * <p>A Flowable task that spawns children has one PENDING Child task run saved per child,
 * and its own Task run stays RUNNING until they have all settled. The children of an
 * Iteration, or of a branch, run in declared order, each once the one before it succeeded; a
 * Waiting one holds back the rest of them until its wake time, and a failed one skips them,
 * while the other Iterations follow the error handling: a child's failure propagates to its
 * parent, so it trips FAIL_FAST as soon as it ends if its parent's failure would. At most the
 * ForEach's concurrency of Iterations are in flight at a time: those whose current child is
 * running on a worker, or is a Flowable task with a child of its own in flight or about to
 * start, at any depth. An Iteration with nothing under it but Waiting Task runs is not in
 * flight. Once its children have settled, the parent ends with their outputs: SUCCESS, FAILED
 * with the error of its first child that failed on its own rather than cancelled by FAIL_FAST,
 * or otherwise as a Cancelled task run.
 * FAIL_FAST also skips every PENDING child.
 *
 * <p>It reads the time from the given {@link InstantSource} only.
 *
 * <p>Not thread-safe: one instance serves one call to the runner and is confined to the
 * runner thread. Call {@link #open} once before anything else. Workers only ever see the
 * immutable {@link StartedTaskRun} snapshots it hands out.
 */
public final class ExecutionPlanner {

    private static final Logger log = LoggerFactory.getLogger(ExecutionPlanner.class);

    private static final String WORKER_LOST = "WORKER_LOST";
    private static final String WORKER_LOST_MESSAGE = "Task run was running on a worker that stopped";

    private enum State { PENDING, RUNNING, SUCCEEDED, FAILED, SKIPPED, WAITING }

    private record WaitingTaskRun(TaskRun taskRun, Instant until) {}

    private record PlannedAttempt(TaskRun taskRun, Instant earliestStart) {}

    /**
     * A Task run that spawned Child task runs, RUNNING until they have all settled, and the ids
     * of its children in declared order: one list per Iteration of a ForEach, or a single list
     * for the branch an If or a Switch took.
     */
    private record Parent(TaskRun taskRun, TaskDefinition task, int concurrency, List<List<UUID>> iterations) {}

    private final TaskRunRepository taskRuns;
    private final TaskRunSequence sequence;
    private final InstantSource clock;

    private Execution execution;
    private WorkflowRevision revision;
    private final List<TaskDefinition> tasks = new ArrayList<>();
    private final Map<TaskId, List<TaskId>> dependencies = new HashMap<>();
    private final Map<TaskId, State> states = new HashMap<>();
    private final Map<String, Object> outputs = new LinkedHashMap<>();
    private final Map<UUID, WaitingTaskRun> waiting = new LinkedHashMap<>();
    private final Map<TaskId, PlannedAttempt> plannedAttempts = new LinkedHashMap<>();
    private final Map<UUID, Parent> parents = new LinkedHashMap<>();
    private final Map<UUID, TaskRun> children = new HashMap<>();
    private String failFastReason;
    private TaskRun firstFailure;

    public ExecutionPlanner(TaskRunRepository taskRuns, TaskRunSequence sequence, InstantSource clock) {
        this.taskRuns = taskRuns;
        this.sequence = sequence;
        this.clock = clock;
    }

    /**
     * Builds the DAG of the revision's Tasks and takes up, for each Task, the latest root Task
     * run already saved for the Execution, and the Child task runs of every RUNNING one. A
     * SUCCESS, FAILED or SKIPPED Task run is final and never runs again: a SUCCESS one's outputs
     * feed its dependents, and a FAILED one has the consequences it had when it failed, as in
     * {@link #record}, except that a Task downstream of it that already has a Task run keeps it.
     * FAILED ones are taken up before Cancelled task runs, so that FAIL_FAST and the verdict name
     * the failure that cancelled them.
     * A Waiting one keeps holding back its dependents until the wake time in its outputs
     * ({@code until}), and {@link #ready()} saves it as SUCCESS once that time has been reached;
     * without {@code until} it is due at once. A Waiting Child task run holds back the rest of
     * its Iteration or branch the same way. A RUNNING one whose next Attempt is planned starts
     * that Attempt once its earliest start time is reached. A RUNNING one that has Child task
     * runs, itself a root or a child, stays RUNNING until they have all settled, as after it
     * started them: its PENDING ones start as {@link #ready()} offers them, at most its
     * {@link TaskRun#iterationConcurrency} Iterations at a time, and if they have all settled
     * already, it ends here. Any other RUNNING one was left by a worker that stopped: its
     * Attempt is saved as FAILED with code {@code WORKER_LOST}, a retryable failure, so the
     * Task's retry policy applies as in {@link #record}; a Child task run has none, so its
     * failure is final. PENDING root Task runs are ignored.
     */
    public void open(Execution execution, WorkflowRevision revision, List<TaskRun> rows) {
        this.execution = execution;
        this.revision = revision;
        TaskId previous = null;
        for (var task : revision.definition().tasks()) {
            tasks.add(task);
            dependencies.put(task.id(), task.effectiveDependsOn(previous));
            states.put(task.id(), State.PENDING);
            previous = task.id();
        }
        // Before Attempts, a retry was a Task run of its own: a Task may have several, and the
        // latest says where it stands.
        var latest = new LinkedHashMap<TaskId, TaskRun>();
        for (var row : rows) {
            if (row.isRoot() && states.containsKey(row.taskId())) {
                latest.merge(row.taskId(), row, (kept, other) -> other.sequence() > kept.sequence() ? other : kept);
            }
        }
        // A Child task run saved without the Task it runs, before migration V6, cannot start
        // again: its parent is closed as left by a worker that stopped.
        var childRows = rows.stream()
                .filter(row -> !row.isRoot() && row.childTask() != null)
                .sorted(Comparator.comparingInt(TaskRun::sequence))
                .toList();
        var childRunsByParent = childRows.stream().collect(Collectors.groupingBy(TaskRun::parentTaskRunId));
        var failed = new ArrayList<TaskRun>();
        var leftRunning = new ArrayList<TaskRun>();
        for (var row : latest.values()) {
            switch (row.state()) {
                case SUCCESS -> succeed(row);
                case FAILED -> failed.add(row);
                case SKIPPED -> states.put(row.taskId(), State.SKIPPED);
                case WAITING -> holdBack(row, wakeTimeOf(row));
                case RUNNING -> row.plannedAttempt().ifPresentOrElse(
                        planned -> holdBackUntilDue(row, planned.earliestStartAt()),
                        () -> {
                            states.put(row.taskId(), State.RUNNING);
                            takeUpRunning(row, childRunsByParent, leftRunning);
                        });
                case PENDING -> { }
            }
        }
        // In sequence order, a parent is taken up before its own Child task runs. Those of a
        // Task run that ended had all settled.
        for (var row : childRows) {
            if (!parents.containsKey(row.parentTaskRunId())) {
                continue;
            }
            switch (row.state()) {
                case FAILED -> failed.add(row);
                case RUNNING -> takeUpRunning(row, childRunsByParent, leftRunning);
                case WAITING -> holdBack(row, wakeTimeOf(row));
                case PENDING, SUCCESS, SKIPPED -> { }
            }
        }
        // Settled once every planned Attempt is known, so that tripping FAIL_FAST cancels them
        // all; FAILED ones first, so that FAIL_FAST names a Task that failed, not a lost worker,
        // and Cancelled task runs after the failure that cancelled them.
        failed.sort(Comparator.comparing(TaskRun::isCancelled));
        failed.forEach(row -> taskRunEnded(taskOf(row), row));
        if (firstFailure != null) {
            firstFailure = failedOnItsOwn(firstFailure, childRunsByParent);
        }
        leftRunning.forEach(this::closeAsWorkerLost);
        // A worker may have stopped after the last child of a parent settled, before the parent ended.
        List.copyOf(parents.values()).forEach(this::endWhenSettled);
    }

    // A RUNNING Task run with Child task runs waits for them; any other was left by a worker that stopped.
    private void takeUpRunning(TaskRun row, Map<UUID, List<TaskRun>> childRunsByParent, List<TaskRun> leftRunning) {
        if (childRunsByParent.containsKey(row.id())) {
            addParent(row, taskOf(row), childRunsByParent.get(row.id()));
        } else {
            leftRunning.add(row);
        }
    }

    /**
     * What may start now. First the root Tasks, in declared order, not started yet
     * or with a planned Attempt whose earliest start time has been reached, and with every Task
     * they depend on SUCCESS, or FAILED if that Task allows failure; then the Child task runs,
     * by parent, Iteration and declared order. Empty once FAIL_FAST tripped: nothing new starts
     * after it.
     *
     * <p>Not a pure read: it first saves as SUCCESS, with the same outputs, every Waiting Task
     * run whose wake time has been reached, so that what it held back may start. Waking a
     * Child task run may end its parent.
     */
    public List<ScheduledStep> ready() {
        wakeDueTaskRuns();
        if (failFastReason != null) {
            return List.of();
        }
        var now = clock.instant();
        var roots = tasks.stream()
                .filter(task -> states.get(task.id()) == State.PENDING)
                .filter(task -> dependencies.get(task.id()).stream().allMatch(this::isSettledForDependents))
                .filter(task -> !plannedAttempts.containsKey(task.id())
                        || !plannedAttempts.get(task.id()).earliestStart().isAfter(now))
                .map(ScheduledStep::root);
        return Stream.concat(roots, readyChildren()).toList();
    }

    // In each Iteration, the first child not settled yet starts once the one before it
    // succeeded, while fewer than its parent's concurrency of Iterations are in flight. A
    // Waiting child holds back the rest of its Iteration without keeping it in flight, so once
    // it wakes, its Iteration continues as soon as fewer than its parent's concurrency are in
    // flight, ahead of the Iterations after it.
    private Stream<ScheduledStep> readyChildren() {
        var ready = new ArrayList<ScheduledStep>();
        for (var parent : parents.values()) {
            var nextOfEachIteration = nextOfEachIteration(parent);
            var inFlight = nextOfEachIteration.stream().filter(this::isInFlight).count();
            for (var child : nextOfEachIteration) {
                if (child.state() == TaskRunState.PENDING && inFlight < parent.concurrency()) {
                    ready.add(ScheduledStep.forChildTaskRun(child));
                    inFlight++;
                }
            }
        }
        return ready.stream();
    }

    private List<TaskRun> nextOfEachIteration(Parent parent) {
        return parent.iterations().stream()
                .flatMap(iteration -> iteration.stream().map(children::get)
                        .filter(child -> !child.state().isTerminal())
                        .limit(1))
                .toList();
    }

    // A Flowable task counts while a child of its own is in flight or about to start, so that
    // its Iteration stays in flight while it has work and not while it only Waits.
    private boolean isInFlight(TaskRun child) {
        var nested = parents.get(child.id());
        return child.state() == TaskRunState.RUNNING
                && (nested == null || nextOfEachIteration(nested).stream()
                        .anyMatch(next -> next.state() == TaskRunState.PENDING || isInFlight(next)));
    }

    /**
     * Starts the next Attempt of the Task run of a step {@link #ready()} returned, the planned
     * one if there is one, saves the Task run RUNNING and hands back its snapshot, whose
     * context holds the outputs of every root Task finished so far, and a child's Iteration
     * value and index, and which tells, through
     * {@link StartedTaskRun#tripsFailFast}, which Outcomes {@link #record} would trip FAIL_FAST on.
     */
    public StartedTaskRun start(ScheduledStep step) {
        if (step.taskRunId() != null) {
            return startChild(step);
        }
        var task = step.taskDef();
        var planned = plannedAttempts.remove(task.id());
        var taskRun = taskRuns.save(planned != null
                ? planned.taskRun().started()
                : newTaskRun(task).started());
        states.put(task.id(), State.RUNNING);
        return new StartedTaskRun(taskRun, task, contextFor(taskRun, step),
                hasAttemptsLeft(task, taskRun), failureTripsFailFast(task));
    }

    private StartedTaskRun startChild(ScheduledStep step) {
        var taskRun = taskRuns.save(children.get(step.taskRunId()).started());
        children.put(taskRun.id(), taskRun);
        return new StartedTaskRun(taskRun, step.taskDef(), contextFor(taskRun, step),
                hasAttemptsLeft(step.taskDef(), taskRun), childFailureTripsFailFast(taskRun));
    }

    /**
     * Saves how the running Attempt of a started Task run ended, on the row {@code started}
     * carries, and applies its consequences. Once FAIL_FAST tripped, a failure ends the Task
     * run as FAILED with code {@code CANCELLED} and a message naming the Task that tripped it,
     * while the Attempt keeps its own error. Before that, a retryable failure with Attempts left
     * under the Task's retry policy plans the next Attempt, held back until its earliest start
     * time. Any other failure ends the Task run; if its Task does not allow failure, it saves
     * every Task downstream of it as SKIPPED and trips FAIL_FAST under that error handling,
     * which cancels every planned Attempt and every Waiting Task run and saves every Task not
     * started yet as SKIPPED. A failed Child task run skips the rest of its Iteration and trips
     * FAIL_FAST if its parent's failure would. A Wait holds back until its wake time the Tasks
     * that depend on it, or, for a Child task run, the rest of its Iteration or branch. Children
     * a Flowable task spawns are saved as PENDING Child task runs. Once FAIL_FAST tripped, a
     * Task run that Waits or spawns children is cancelled instead.
     */
    public void record(StartedTaskRun started, Outcome outcome) {
        var task = started.task();
        var running = started.taskRun();
        switch (outcome) {
            case Outcome.Failed _, Outcome.Crashed _ when failFastReason != null ->
                    taskRunEnded(task, saveCancelled(outcome.endedOn(running)));
            case Outcome.Failed failed when started.retries(failed) ->
                    planNextAttempt(task, running.withInputs(failed.resolvedInputs())
                            .attemptFailed(failed.code(), failed.message()));
            case Outcome.Spawned _, Outcome.WaitUntil _ when failFastReason != null ->
                    taskRunEnded(task, saveCancelled(running));
            case Outcome.Spawned spawned -> spawn(started, spawned);
            case Outcome.WaitUntil wait -> holdBack(taskRuns.save(outcome.endedOn(running)), wait.until());
            case Outcome.Succeeded _, Outcome.Failed _, Outcome.Crashed _ ->
                    taskRunEnded(task, taskRuns.save(outcome.endedOn(running)));
        }
    }

    // A Task run that ended SUCCESS or FAILED.
    private void taskRunEnded(TaskDefinition task, TaskRun ended) {
        if (!ended.isRoot()) {
            childEnded(ended);
        } else if (ended.state() == TaskRunState.SUCCESS) {
            succeed(ended);
        } else {
            fail(task, ended);
        }
    }

    // Saved together, so that a worker that stops meanwhile leaves the parent without children, to
    // be closed as WORKER_LOST on resume, rather than with some of them, to end without the others.
    private void spawn(StartedTaskRun started, Outcome.Spawned spawned) {
        var parentRun = started.taskRun().withIterationConcurrency(spawned.concurrency());
        var toSave = new ArrayList<>(List.of(parentRun));
        for (var child : spawned.children()) {
            toSave.add(TaskRun.createChild(execution.id(), parentRun.id(), child.iteration(), sequence.next(),
                    new ChildTask(child.taskDef(), child.contextOverrides())));
        }
        var saved = taskRuns.saveAll(toSave);
        endWhenSettled(addParent(saved.getFirst(), started.task(), saved.subList(1, saved.size())));
    }

    // Its Child task runs are in declared order: by Iteration, then by their order in the Iteration.
    private Parent addParent(TaskRun taskRun, TaskDefinition task, List<TaskRun> childRuns) {
        var iterations = new LinkedHashMap<Integer, List<UUID>>();
        for (var child : childRuns) {
            children.put(child.id(), child);
            iterations.computeIfAbsent(child.iteration(), _ -> new ArrayList<>()).add(child.id());
        }
        var concurrency = taskRun.iterationConcurrency();
        var parent = new Parent(taskRun, task, concurrency == null ? 1 : Math.max(1, concurrency),
                List.copyOf(iterations.values()));
        parents.put(taskRun.id(), parent);
        return parent;
    }

    private void childEnded(TaskRun child) {
        children.put(child.id(), child);
        var parent = parentOf(child);
        if (child.state() == TaskRunState.FAILED) {
            skipTheRestOfTheIterationOf(parent, child);
            if (failureCounts(rootTaskOf(child))) {
                nameIfFirstFailure(child);
            }
            if (childFailureTripsFailFast(child)) {
                tripFailFast(child);
            }
        }
        endWhenSettled(parent);
    }

    private void skipTheRestOfTheIterationOf(Parent parent, TaskRun failed) {
        var iteration = parent.iterations().stream()
                .filter(ids -> ids.contains(failed.id()))
                .findFirst().orElseThrow();
        iteration.subList(iteration.indexOf(failed.id()) + 1, iteration.size()).forEach(this::skipIfPending);
    }

    // Once FAIL_FAST tripped no child starts; a parent whose children have all settled ends.
    private void skipPendingChildren() {
        var running = List.copyOf(parents.values());
        running.forEach(parent -> parent.iterations().stream().flatMap(List::stream).forEach(this::skipIfPending));
        running.forEach(this::endWhenSettled);
    }

    private void skipIfPending(UUID childId) {
        var child = children.get(childId);
        if (child.state() == TaskRunState.PENDING) {
            children.put(childId, taskRuns.save(child.skipped()));
        }
    }

    // Ends a parent whose children have all settled, with their outputs. It fails with the error
    // of its first child that failed on its own; when FAIL_FAST tripped on another Task run, its
    // children may all have been cancelled or skipped instead, and so is it.
    private void endWhenSettled(Parent parent) {
        var parentChildren = parent.iterations().stream().flatMap(List::stream).map(children::get).toList();
        // Ending a nested parent may end its own parent, which skipPendingChildren then reaches.
        if (!parents.containsKey(parent.taskRun().id())
                || !parentChildren.stream().allMatch(child -> child.state().isTerminal())) {
            return;
        }
        parents.remove(parent.taskRun().id());
        var childOutputs = outputsOf(parent);
        var failedOnItsOwn = parentChildren.stream()
                .filter(child -> child.state() == TaskRunState.FAILED)
                .filter(child -> failFastReason == null || !child.isCancelled())
                .findFirst();
        TaskRun ended;
        if (parentChildren.stream().allMatch(child -> child.state() == TaskRunState.SUCCESS)) {
            ended = taskRuns.save(parent.taskRun().succeeded(childOutputs));
        } else if (failedOnItsOwn.isPresent()) {
            var failed = failedOnItsOwn.get();
            ended = taskRuns.save(parent.taskRun().withOutputs(childOutputs)
                    .failed(failed.errorCode(), childFailureMessage(failed, failed.errorMessage())));
        } else {
            ended = saveCancelled(parent.taskRun().withOutputs(childOutputs));
        }
        taskRunEnded(parent.task(), ended);
    }

    private Parent parentOf(TaskRun child) {
        return parents.get(child.parentTaskRunId());
    }

    private static String childFailureMessage(TaskRun child, String message) {
        return "Child " + child.taskId().value()
                + (child.iteration() == null ? "" : " of Iteration " + child.iteration())
                + " failed: " + message;
    }

    // A ForEach's children carry their Iteration: each child's outputs are a list with one entry
    // per Iteration, null where it did not succeed. A branch's are the outputs of each child
    // that succeeded.
    private Map<String, Object> outputsOf(Parent parent) {
        var iterations = parent.iterations();
        var outputs = new LinkedHashMap<String, Object>();
        var byIteration = new LinkedHashMap<String, Object[]>();
        for (int index = 0; index < iterations.size(); index++) {
            for (var id : iterations.get(index)) {
                var child = children.get(id);
                var childOutputs = child.state() == TaskRunState.SUCCESS ? child.outputs() : null;
                if (child.iteration() == null) {
                    if (childOutputs != null) {
                        outputs.put(child.taskId().value(), childOutputs);
                    }
                } else {
                    byIteration.computeIfAbsent(child.taskId().value(), _ -> new Object[iterations.size()])[index] =
                            childOutputs;
                }
            }
        }
        byIteration.forEach((childId, entries) ->
                outputs.put(childId, Collections.unmodifiableList(Arrays.asList(entries))));
        return outputs;
    }

    private static boolean failureCounts(TaskDefinition task) {
        return !task.allowFailure();
    }

    private boolean failureTripsFailFast(TaskDefinition task) {
        return failureCounts(task) && revision.definition().errorHandling() == ErrorHandling.FAIL_FAST;
    }

    // A child's failure ends its parent FAILED, so it counts, and trips FAIL_FAST, when its root
    // Task's failure would.
    private TaskDefinition rootTaskOf(TaskRun child) {
        var parent = parentOf(child);
        return parent.taskRun().isRoot() ? parent.task() : rootTaskOf(parent.taskRun());
    }

    private boolean childFailureTripsFailFast(TaskRun child) {
        return failureTripsFailFast(rootTaskOf(child));
    }

    private boolean isSettledForDependents(TaskId taskId) {
        return switch (states.get(taskId)) {
            case SUCCEEDED -> true;
            case FAILED -> !failureCounts(taskOf(taskId));
            case PENDING, RUNNING, SKIPPED, WAITING -> false;
        };
    }

    private void fail(TaskDefinition task, TaskRun failed) {
        states.put(task.id(), State.FAILED);
        if (!failureCounts(task)) {
            return;
        }
        nameIfFirstFailure(failed);
        skipDownstreamOf(task.id());
        if (failureTripsFailFast(task)) {
            tripFailFast(failed);
        }
    }

    // The first failure that trips FAIL_FAST names it; nothing new starts after it.
    private void tripFailFast(TaskRun failed) {
        if (failFastReason != null) {
            return;
        }
        failFastReason = rootTaskFailureMessage(failed, failed.errorMessage());
        cancelPlannedAttempts();
        cancelWaitingTaskRuns();
        skipNotStarted(taskId -> true);
        skipPendingChildren();
    }

    // Named before FAIL_FAST trips, so never one of the Task runs it cancels. A parent fails only
    // after its child did, so the child is named.
    private void nameIfFirstFailure(TaskRun failed) {
        if (firstFailure == null) {
            firstFailure = failed;
        }
    }

    // The Child task run, at any depth, whose error a parent that failed took: its first child
    // that failed and was not cancelled. The Task run itself when the saved rows hold none.
    private static TaskRun failedOnItsOwn(TaskRun failed, Map<UUID, List<TaskRun>> childRunsByParent) {
        return childRunsByParent.getOrDefault(failed.id(), List.of()).stream()
                .filter(child -> child.state() == TaskRunState.FAILED && !child.isCancelled())
                .findFirst()
                .map(child -> failedOnItsOwn(child, childRunsByParent))
                .orElse(failed);
    }

    // A Child task run is never retried.
    private FailureCause causeOf(TaskRun failed) {
        var retryPolicy = failed.isRoot() ? taskOf(failed.taskId()).retryPolicy() : null;
        return new FailureCause(failed.taskId(), failed.latestAttemptNumber(),
                retryPolicy == null ? 1 : retryPolicy.maxAttempts());
    }

    // Built ahead of the parents ending FAILED, which they do only once their other children
    // have settled, with the same message at each level.
    private String rootTaskFailureMessage(TaskRun failed, String message) {
        return failed.isRoot()
                ? "Task " + failed.taskId().value() + " failed: " + message
                : rootTaskFailureMessage(parentOf(failed).taskRun(), childFailureMessage(failed, message));
    }

    private void skipDownstreamOf(TaskId failed) {
        skipNotStarted(downstreamOf(failed)::contains);
    }

    private void skipNotStarted(Predicate<TaskId> toSkip) {
        for (var task : tasks) {
            // A Task saved SKIPPED before the Execution resumed keeps its Task run.
            if (toSkip.test(task.id()) && states.get(task.id()) == State.PENDING) {
                taskRuns.save(newTaskRun(task).skipped());
                states.put(task.id(), State.SKIPPED);
            }
        }
    }

    private Set<TaskId> downstreamOf(TaskId taskId) {
        var downstream = new HashSet<TaskId>();
        var toVisit = new ArrayDeque<>(List.of(taskId));
        while (!toVisit.isEmpty()) {
            var visited = toVisit.poll();
            for (var task : tasks) {
                if (dependencies.get(task.id()).contains(visited) && downstream.add(task.id())) {
                    toVisit.add(task.id());
                }
            }
        }
        return downstream;
    }

    private void closeAsWorkerLost(TaskRun leftRunning) {
        log.warn("Task {} Attempt {} was running on a worker that stopped",
                leftRunning.taskId().value(), leftRunning.latestAttemptNumber());
        var task = taskOf(leftRunning);
        if (hasAttemptsLeft(task, leftRunning)) {
            planNextAttempt(task, leftRunning.attemptFailed(WORKER_LOST, WORKER_LOST_MESSAGE));
        } else {
            taskRunEnded(task, taskRuns.save(leftRunning.failed(WORKER_LOST, WORKER_LOST_MESSAGE)));
        }
    }

    // A child has no retry policy. Once FAIL_FAST tripped nothing new starts, so a planned
    // Attempt would never run.
    private boolean hasAttemptsLeft(TaskDefinition task, TaskRun taskRun) {
        return taskRun.isRoot()
                && failFastReason == null
                && task.retryPolicy() != null
                && task.retryPolicy().shouldRetry(taskRun.latestAttemptNumber());
    }

    private void planNextAttempt(TaskDefinition task, TaskRun attemptFailed) {
        var earliestStart = clock.instant().plus(task.retryPolicy().computeDelay(attemptFailed.latestAttemptNumber()));
        var planned = taskRuns.save(attemptFailed.nextAttemptPlanned(earliestStart));
        log.info("Task {} Attempt {} starts no earlier than {}",
                task.id().value(), planned.latestAttemptNumber(), earliestStart);
        holdBackUntilDue(planned, earliestStart);
    }

    private void holdBackUntilDue(TaskRun taskRun, Instant earliestStart) {
        states.put(taskRun.taskId(), State.PENDING);
        plannedAttempts.put(taskRun.taskId(), new PlannedAttempt(taskRun, earliestStart));
    }

    private void cancelPlannedAttempts() {
        for (var planned : plannedAttempts.values()) {
            log.info("Task {} Attempt {} cancelled: {}", planned.taskRun().taskId().value(),
                    planned.taskRun().latestAttemptNumber(), failFastReason);
            var cancelled = saveCancelled(planned.taskRun());
            fail(taskOf(cancelled.taskId()), cancelled);
        }
        plannedAttempts.clear();
    }

    private void cancelWaitingTaskRuns() {
        for (var wait : waiting.values()) {
            var taskRun = wait.taskRun();
            log.info("Task {} Waiting until {} cancelled: {}",
                    taskRun.taskId().value(), wait.until(), failFastReason);
            taskRunEnded(taskOf(taskRun), saveCancelled(taskRun));
        }
        waiting.clear();
    }

    private TaskRun saveCancelled(TaskRun taskRun) {
        return taskRuns.save(taskRun.cancelled("Cancelled: " + failFastReason));
    }

    /**
     * When the runner must look at {@link #ready()} again even if no Task run completes: the
     * earliest of the wake times of the Waiting Task runs and the earliest start times of the
     * planned Attempts, which may already have passed. Empty when there is neither.
     */
    public Optional<Instant> nextWake() {
        return Stream.concat(
                        waiting.values().stream().map(WaitingTaskRun::until),
                        plannedAttempts.values().stream().map(PlannedAttempt::earliestStart))
                .min(Comparator.naturalOrder());
    }

    /** Whether FAIL_FAST has tripped: nothing new starts after it. */
    public boolean failFastTripped() {
        return failFastReason != null;
    }

    /**
     * How the Execution ends. Valid only when nothing is in flight and {@link #ready()} is
     * empty. In order: Failed if FAIL_FAST tripped; Suspended until {@link #nextWake()} if a
     * Task run is Waiting or has a planned Attempt; Failed if any failure counts; Succeeded
     * otherwise. Failed names the first Task run whose failure counted, with its last Attempt and
     * the maximum its Task's retry policy allows: the one that tripped FAIL_FAST, a Child task run
     * by its own Task id, never a Cancelled task run.
     */
    public Verdict verdict() {
        if (failFastReason != null) {
            return new Verdict.Failed(failFastReason, causeOf(firstFailure));
        }
        var earliestWake = nextWake();
        if (earliestWake.isPresent()) {
            return new Verdict.Suspended(earliestWake.get());
        }
        if (tasks.stream().anyMatch(task -> states.get(task.id()) == State.FAILED && failureCounts(task))) {
            return new Verdict.Failed("One or more tasks failed", causeOf(firstFailure));
        }
        return new Verdict.Succeeded(outputs);
    }

    private void wakeDueTaskRuns() {
        var now = clock.instant();
        var due = waiting.values().stream()
                .filter(wait -> !wait.until().isAfter(now))
                .toList();
        for (var wait : due) {
            var taskRun = wait.taskRun();
            waiting.remove(taskRun.id());
            taskRunEnded(taskOf(taskRun), taskRuns.save(taskRun.succeeded(taskRun.outputs())));
        }
    }

    private void succeed(TaskRun taskRun) {
        states.put(taskRun.taskId(), State.SUCCEEDED);
        outputs.put(taskRun.taskId().value(), taskRun.outputs());
    }

    private void holdBack(TaskRun taskRun, Instant until) {
        if (taskRun.isRoot()) {
            states.put(taskRun.taskId(), State.WAITING);
        } else {
            children.put(taskRun.id(), taskRun);
        }
        waiting.put(taskRun.id(), new WaitingTaskRun(taskRun, until));
    }

    // A Waiting Task run saved by Wait 1.0.0 has no until; its Execution was suspended until
    // the latest wake time, so it is due when the Execution resumes.
    private static Instant wakeTimeOf(TaskRun row) {
        return row.outputs().get("until") instanceof String until ? Instant.parse(until) : Instant.EPOCH;
    }

    private TaskRun newTaskRun(TaskDefinition task) {
        return TaskRun.create(execution.id(), task.id(), task.type(), sequence.next(), Map.of());
    }

    private TaskDefinition taskOf(TaskId taskId) {
        return tasks.stream().filter(task -> task.id().equals(taskId)).findFirst().orElseThrow();
    }

    // A root Task run's Task is in the Workflow; a Child task run carries its own.
    private TaskDefinition taskOf(TaskRun taskRun) {
        return taskRun.isRoot() ? taskOf(taskRun.taskId()) : taskRun.childTask().task();
    }

    private ExecutionContext contextFor(TaskRun taskRun, ScheduledStep step) {
        var definition = revision.definition();
        return new ExecutionContext(
                execution.id(),
                taskRun.id(),
                definition.namespaceKey().namespace(),
                definition.namespaceKey().key(),
                revision.revision(),
                Map.copyOf(outputs),
                Map.of(),
                execution.inputs(),
                step.contextOverrides());
    }
}
