# Product

## Register

product

## Users

**Primary: the Workflow author.** An engineer who builds and edits
automation Workflows: composing a DAG of Tasks, round-tripping YAML (YAML
is the canonical source of truth), wiring plugins, saving immutable
revisions. A *creation and design* task, highly iterative.

**Secondary: the operator.** An engineer who supervises and debugs
Executions: the Executions list, an Execution's DAG, its logs, Kill.
Context: monitoring, incidents, diagnosis; reading state under time
pressure.

Both profiles are technical and at ease with a CLI and YAML (the platform
ships a Go CLI, `wf`; Workflows are written in YAML).

## Product Purpose

The authoring and monitoring surface of a workflow-automation engine
(Java/Spring backend, Postgres as the queue, event-driven). It exists so
that an engineer can build, version, run and observe Workflows without
writing YAML by hand in an editor or calling the API with curl. Success:
the author goes from intent → valid Workflow → saved revision → observed
Execution, quickly and without leaving the tool. The UI never becomes the
bottleneck or the source of confusion.

## Brand Personality

Voice: **sharp, precise, frictionless**. A power tool for engineers, not a
consumer app. Emotional goal: the user feels *in command*: every action is
one shortcut away, the tool keeps pace with their thinking, nothing gets
in the way. **Interaction speed is the dominant design driver: when two
designs conflict, the faster one to operate wins.** Keyboard-first and
driven by a command palette (in the spirit of Raycast); the mouse is
optional, not required.

## Anti-references

It must neither look nor feel like:

- **A Linear clone.** The interface reuses a few of Linear's primitives at
  most and deliberately diverges from its visual direction.
- **A generic SaaS dashboard.** No Bootstrap or Material defaults, no grids
  of identical cards, no hero metrics, no purple gradients. The "AI slop"
  look is banned.
- **An ugly legacy tool.** No Jenkins, Airflow or old Grafana: dense but
  unreadable, dirty grey, no hierarchy.
- **Over-designed marketing fluff.** No glassmorphism, no atmospheric
  gradients, no gratuitous animation. Decoration that does not serve
  operation is banned.

## Design Principles

1. **Speed is THE feature.** Every primary action is reachable from the
   keyboard in 2 keystrokes or fewer; the command palette is the backbone
   of navigation. A prettier but slower-to-operate design loses.
2. **The tool follows the user.** Instant feedback, no spinner where
   optimistic UI works, no modal where inline works. Latency and friction
   are bugs.
3. **Distinct, not derivative.** A recognizable identity of its own:
   explicitly not Linear, not generic SaaS. Borrow engineering substance
   (the `wf` CLI, canonical YAML), not other tools' skin.
4. **Honest density.** Show the real state (DAG, YAML, logs, statuses)
   without oversimplifying or hiding it; density serves understanding,
   never clutter.
5. **Every element earns its place.** Nothing decorative. An element that
   neither speeds up a task nor clarifies a state is removed.

## Accessibility & Inclusion

- **WCAG 2.1 AA** is the target across the UI (contrast, structure,
  focus).
- **`prefers-reduced-motion`** is respected: DAG animations and
  transitions are reduced or cut on request.
- **Color-blind-safe status system:** the states of Executions and Task
  runs never rely on color alone; an icon, a shape or text completes it.
- **Full keyboard operability:** every key flow (command palette, canvas
  navigation, log drawer, Kill, save) works without a mouse, with visible
  focus.
