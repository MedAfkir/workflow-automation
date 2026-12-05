# The backend judges Workflow definitions; the editor pre-checks against shared cases

The backend is the only judge of a **Workflow** definition: it rejects an invalid one at publish, whichever client sends it, and it gives the Workflow page each **Task** with its **Dependencies** already resolved. The editor still checks a draft locally (Task ids, namespace and key formats, unknown Dependencies, cycles through **Implicit dependencies**) so it flags a mistake as it is made, without a round trip and in demo mode. Since those rules now exist in Java and in TypeScript, `testdata/workflow-definition/cases.yaml` lists Workflows with their expected verdict and Dependencies, and an integration test on the Workflow API and a Vitest test on the editor's draft both run every case: a rule changed on one side only fails CI. A change to a rule in `TaskId`, `NamespaceKey` or `WorkflowDefinition` adds a case. The CLI's lint checks the YAML structure only and stays out of the cases.

## Considered options

- **A dry-run validation endpoint called by the editor on each change**: one copy of the rules, but no feedback without a backend, and the API reports only the first error, without the Task it concerns.
- **One schema generating both sides, or the backend serving its rules through the API**: covers formats only, not cycles through Implicit dependencies, which is where the copies had drifted.
- **Comparing the two verdicts at publish time**: finds a drift only once a user runs into it.
