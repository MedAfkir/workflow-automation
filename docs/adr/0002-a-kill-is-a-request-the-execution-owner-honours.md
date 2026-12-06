# A Kill is a request that the owner of the Execution honours

A **Kill** is stored as a request on the **Execution** or on the **Task run** (`kill_requested_at`), never as a final state. The worker that holds the Execution's lease reads the request in its heartbeat, stops the Task runs it reaches, and its **Execution planner** writes **Killed**, so the planner stays the only writer of Task run states. When no worker holds the Execution (not started yet, or suspended), the API makes it due at once and the next worker to lease it ends it without running anything. Each Task run runs its plugin on a virtual thread of its own, so interrupting one Task run never reaches another one, nor the row being written about it. A plugin that ignores the interruption gets a deadline: after it, the Task run is recorded Killed anyway and anything the plugin writes later is discarded, so its thread may still be running after the Execution shows Killed.

## Considered options

- **A KILLING state written by the API until the worker confirms** (Kestra, Prefect): the lease garbage collector only recovers RUNNING Executions, so a KILLING one whose worker died would never be recovered. Kestra has open issues about Executions stuck in KILLING, and Prefect forces Cancelled after 300 s.
- **The API writes KILLED at once and the worker's later writes are discarded** (n8n, DBOS, Airflow): two writers for the same rows, and the Execution shows Killed while its Task runs are still running.
- **One thread shared by a parent and its sequential Child task runs, attached to each Task run in turn**: no extra threads, but an interruption meant for one Task run can land on the next one, or on the JDBC write that records it.
- **Waiting without limit for a plugin that ignores the interruption** (Kestra): the Execution stays stopping for as long as the plugin runs, and nothing tells the user why.
