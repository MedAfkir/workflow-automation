# An Idempotency key lives on its Execution and never expires

An **Idempotency key** is stored on the **Execution** it created, unique per **Workflow**, and holds for as long as that Execution exists: there is no expiry window and no separate key table. Creating an Execution with a key is then one insert that the database's uniqueness check settles, so two requests that arrive together with one key get one Execution, the later one waiting for the first to commit, and a request replayed days later (a client retry, a webhook redelivery, a trigger firing twice for the same reason) never runs the Workflow again. The cost is that a key cannot be reused on the same Workflow: running it again takes a new key.

## Considered options

- **A key table with a 24-hour window** (Stripe, the IETF `Idempotency-Key` draft), which the code had without enforcing it: the window has to be checked on every read and purged by a job, the key and the Execution are two rows whose concurrent duplicates need handling of their own, and a replay after the window runs the Workflow again.
- **Keys scoped to the namespace**, as the code had: one key sent to two Workflows of a namespace returned the first Workflow's Execution for the second.
