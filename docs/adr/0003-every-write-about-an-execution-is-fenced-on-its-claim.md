# Every write about an Execution is fenced on the claim that holds it

Each time an instance takes an **Execution**, it gets a fresh claim token, and Postgres applies a runner's writes (the Execution row, its **Task runs** and their **Attempts**) only while that token is still the Execution's, checked in the same transaction as the write. A runner that lost its claim therefore writes nothing, even before it notices. The Execution queue, the only module that changes an Execution's state, holds the check.

## Considered options

- **Fence on the instance id in `leased_by`**: an instance that takes the same Execution again, after a pause or a Postgres outage longer than the lease, runs it twice under one id, and Postgres cannot tell the two runners apart.
- **Stop recording in the runner once a renewal fails**: between another instance's claim and the next renewal (up to 100 s, longer while Postgres is unreachable), the old runner overwrites Task runs and deletes Attempts.
