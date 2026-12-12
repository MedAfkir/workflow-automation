# AGENTS.md

Guidance for coding agents working in this repository.

## Project

A workflow orchestration engine: a **Workflow** is a DAG of **Tasks**, and each run of it is an **Execution**. Gradle multi-module backend (Java 26, Spring Boot 4), PostgreSQL as both source of truth and work queue, React + TypeScript frontend, Go CLI (`wf`). [README.md](README.md) covers the stack, the layout and how to run each part.

The domain vocabulary lives in [GLOSSARY.md](GLOSSARY.md). Name classes, tests, issues and PRs with its terms.

## Read first

- **Agree on the approach before editing code.** For anything beyond a typo, lay out the options with a recommendation and wait for the maintainer's pick.
- **Define done first**: name the test that goes red today and green after the change.
- **Surgical changes.** Touch only what the goal needs. An unrelated cleanup gets its own issue.
- **Reuse before writing.** The pattern you need almost always exists already: find the closest equivalent in the codebase and follow it.
- **Simple over clever.** A new interface earns its place with a second real implementation; until then, call the concrete class.
- **Run the narrowest check** from [What to run after a change](#what-to-run-after-a-change), and report its result.

## Comments and Javadoc

The default is no comment: accurate names carry the meaning. Write one sentence only when a reader would otherwise ask **why**: a non-obvious constraint, an ordering or concurrency requirement the code cannot express, a workaround (link the issue), or a deliberate omission. When the code beside a comment changes, update the comment or delete it.

Javadoc states the **contract**: what a caller must know that the signature does not say (preconditions, nullability, thread-safety, side effects, ordering). Write it on types used across modules and on sealed result types; leave getters, self-explanatory records and plain overrides bare.

## Architecture

| Module | Holds |
|---|---|
| `core/core-domain` | Domain model and repository ports. JDK only. |
| `core/core-plugin-sdk` | The plugin contract. Spring-free. |
| `core/core-plugin-builtin` | Built-in tasks (Http, Log, ForEach, If, Wait, …). |
| `core/core-engine` | Execution engine: dispatch, leases, the runner, retries. |
| `infrastructure/infra-*` | Adapters: Postgres persistence and Flyway, Pebble templating, YAML parsing, secrets (env, DB, Vault). |
| `applications/app-api` | The Spring Boot app: REST API, SSE log streaming, wiring. |
| `frontend/` | Web UI. |
| `cli/` | The `wf` command-line client (Go). |

`ArchitectureTest` (in `app-api`) enforces the boundaries: the domain depends on the JDK only, the domain and plugin SDK are Spring-free, the engine depends on ports and never on `infrastructure`, and injection goes through constructors with final fields.

### Runtime rules

- **Postgres is the only shared state.** Several instances run side by side, and an Execution can move to another instance after its lease expires or after it suspends. Everything that must survive a crash or a hand-over lives in a table.
- Dispatch claims executions with `SELECT … FOR UPDATE SKIP LOCKED` and time-bound leases. Long work renews its lease within the TTL.
- Workers run on virtual threads with `StructuredTaskScope`, a preview API in JDK 26. Gradle passes `--enable-preview`; a scratch file runs with `java --enable-preview --source 26 File.java`.

### Java conventions

- Records for data carriers; sealed interfaces with pattern-matching `switch` for closed sets of outcomes (see `StepResult`); enums for fixed states.
- A schema change is a new Flyway file `V<n>__<what>.sql` in `infrastructure/infra-persistence/src/main/resources/db/migration/`. An applied migration is immutable: fix forward with the next version.
- A change to a rule in `TaskId`, `NamespaceKey` or `WorkflowDefinition` adds a case to `testdata/workflow-definition/cases.yaml`. Both the Workflow API and the editor run every case. When they disagree, the backend is right: fix the case, then the editor.

## What to run after a change

Start with the narrowest command that covers what you touched, and widen it once that passes. On Windows PowerShell, use `.\gradlew.bat` in place of `./gradlew`.

| What changed | Run |
|---|---|
| One backend class | `./gradlew :<module path>:test --tests "TheClassTest"`, then `./gradlew :<module path>:test` (e.g. `:core:core-engine:test`) |
| The engine: dispatch, leases, the runner | `./gradlew :core:core-engine:test`, then `./gradlew :applications:app-api:test` |
| Module boundaries, packages, injection | `./gradlew :applications:app-api:test --tests "*ArchitectureTest"` |
| A migration or the persistence adapters | `./gradlew :applications:app-api:test` (Testcontainers: Docker must be running) |
| A plugin, its annotations or the plugin catalog | `./gradlew :applications:app-api:test --tests "*PluginCatalogExportTest"`, then `./gradlew :applications:app-api:pluginCatalog` ([docs/plugin-catalog.md](docs/plugin-catalog.md)) |
| The frontend | `cd frontend && pnpm check`, then `pnpm test`, then `pnpm build` |
| The CLI | `cd cli && go vet ./... && go test ./...` |
| Before pushing | `./gradlew build`, the command CI runs |

## Tests

### When a test earns its place

A test is worth its upkeep when it can fail for a reason a reviewer would care about.

- **New behaviour and every bug fix**: the test goes red on the commit before yours.
- **Edges that break quietly**: an empty input, a null, a boundary, a race, a crash mid-run, a resume.
- **The engine earns the most**: scheduling, leases, retries and resume regress expensively and silently.
- One test per behaviour, written against the behaviour rather than the implementation. When a test no longer describes behaviour anyone relies on, delete it in the same PR.

### Java tests

- Name test methods `should<Behaviour>[When<Condition>]` in camelCase, e.g. `shouldNotRerunAFailedTaskWhenResuming`. Older snake_case tests keep their names until they are rewritten.
- AssertJ for assertions; the body reads as given / when / then.
- In-process fakes (in-memory repositories) over mocks.
- Integration tests end in `IT`, extend `IntegrationTestBase` (a Testcontainers Postgres) and live in `app-api`.
- A test sits in the same package as the code it covers.

## Frontend

Read [frontend/README.md](frontend/README.md) before any frontend change: it holds the layout, the import boundaries and the styling rules. pnpm only; `pnpm check` and `pnpm test` are the CI gate.

## Git and pull requests

- Branch from `develop` and target `develop`.
- Conventional Commits, enforced by `.githooks/commit-msg` (run `scripts/install-hooks.sh` once per clone; the hook lists the types). The scope names the module or area: `engine`, `infra-persistence`, `frontend`, `cli`, `executions`, …
- One PR, one scope. A title that needs two scopes means two PRs.
- The PR description gives the problem, the fix and the evidence (the command you ran and its result), once each. `Closes #<n>` goes on its first line.
- `.githooks/pre-commit` scans staged changes with gitleaks and rejects CRLF in shell scripts and hooks. Secrets, master keys and tokens stay out of commits, issues and logs.

## Agent skills

### Issue tracker

Issues and specs live in GitHub Issues on `MedAfkir/workflow-automation` (public), through the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default triage labels, plus the repo's own type and area labels (`bug`, `refactor`, `backend`, `frontend`, …). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
