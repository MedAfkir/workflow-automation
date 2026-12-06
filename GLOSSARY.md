# Workflow platform

An orchestration engine: a **Workflow** is a graph of **Tasks**, and each run of it is an **Execution**.

## Language

### Definitions

**Workflow**:
A named definition of **Tasks** and the **Dependencies** between them.
_Avoid_: pipeline, flow

**Task**:
One step of a **Workflow**, carried out by a plugin. A Task starts once all its **Dependencies** have finished.
_Avoid_: step, job, node

**Dependency**:
A **Task** that another Task waits for before it starts.
_Avoid_: predecessor, upstream task, prerequisite

**Implicit dependency**:
The **Dependency** a **Task** gets on the Task declared just before it when it says nothing about its Dependencies. The first Task has none, and a Task that declares an empty list has none either: it starts right away.
_Avoid_: default dependency, sequential link

**Flowable task**:
A **Task** that steers the run instead of doing work itself: it starts **Child task runs** (ForEach, If, Switch) or holds back its dependents (Wait).
_Avoid_: control task, container

### Running

**Execution**:
One run of a **Workflow**.
_Avoid_: run, instance, job

**Task run**:
One run of a **Task** within an **Execution**, carried out in one or more **Attempts** once it starts.
_Avoid_: step run, task instance

**Attempt**:
One go at carrying out a **Task run**, numbered from 1. A retry is a new Attempt of the same **Task run**, which may not start before its retry delay has passed; each Attempt keeps its own inputs, outputs and error.
_Avoid_: try, retry number

**Child task run**:
A **Task run** started by a **Flowable task**'s **Task run**, which keeps running until all its children have finished.
_Avoid_: subtask, nested task

**Iteration**:
One pass of a ForEach over a single value. Its **Child task runs** run in declared order, independently of other Iterations.
_Avoid_: loop item, round

**Waiting**:
The state of a **Task run** paused until a wake time. Only the **Tasks** that depend on it are held back; everything else keeps running.
_Avoid_: sleeping, paused

**Suspended execution**:
An **Execution** with nothing left to run until a **Waiting** **Task run** wakes or the next **Attempt** of a **Task run** is due. No worker is busy with it in the meantime.
_Avoid_: paused execution, parked

**Execution planner**:
Keeps the record of every **Task run** of one **Execution** and works out from it what runs next, when a **Task run** whose **Attempt** failed is retried, and how the Execution ends.
_Avoid_: execution journal, execution graph, execution state

### Stopping

**Kill**:
A user's request to stop an **Execution**, or a single **Task run** together with its **Child task runs**, right away. Every Task run it reaches ends **Killed** and is never retried.
_Avoid_: cancel, abort, stop, terminate

**Killed**:
How an **Execution** or a **Task run** ends after a **Kill**. For the rest of its Execution, a Killed Task run counts as a failure.
_Avoid_: cancelled, aborted, stopped

**Cancelled task run**:
A **Task run** the engine stops because a failure elsewhere ends its **Execution**. It ends failed: a user did not ask for it, unlike a **Killed** one.
_Avoid_: killed task run, interrupted task run
