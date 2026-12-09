---
name: workflow-platform-ui
description: "Dense, keyboard-first product tool (in the spirit of Raycast): the authoring and monitoring surface for Workflows. OKLCH neutrals tinted cyan (hue 195), one rare teal accent (10% or less), mono for all machine data, flat depth (tonal scale and hairlines), motion limited to state feedback. Neither a Linear clone nor a generic SaaS dashboard."
colors:
  bg: "oklch(0.165 0.006 195)"
  surface: "oklch(0.205 0.007 195)"
  raised: "oklch(0.245 0.008 195)"
  hover: "oklch(0.275 0.010 195)"
  selected: "oklch(0.305 0.045 195)"
  line: "oklch(0.305 0.010 195)"
  line-strong: "oklch(0.400 0.012 195)"
  fg: "oklch(0.955 0.006 195)"
  fg-dim: "oklch(0.790 0.011 195)"
  fg-mute: "oklch(0.635 0.013 195)"
  accent: "oklch(0.780 0.125 195)"
  accent-dim: "oklch(0.560 0.100 195)"
  fail-wash: "oklch(0.210 0.030 25)"
  fail-wash-hover: "oklch(0.260 0.040 25)"
  fail-wash-selected: "oklch(0.300 0.070 25)"
  run-created: "oklch(0.700 0.018 195)"
  run-running: "oklch(0.720 0.120 235)"
  run-waiting: "oklch(0.780 0.120 75)"
  run-success: "oklch(0.740 0.130 150)"
  run-failed: "oklch(0.660 0.180 25)"
  run-failed-strong: "oklch(0.720 0.150 25)"
  run-killed: "oklch(0.640 0.100 40)"
  run-killed-strong: "oklch(0.720 0.100 40)"
  run-skipped: "oklch(0.550 0.010 195)"
typography:
  title:
    fontFamily: "Berkeley Mono, JetBrains Mono, ui-monospace, SF Mono, Menlo, monospace"
    fontSize: "15px"
    fontWeight: 600
    lineHeight: 1.2
    letterSpacing: "normal"
  body:
    fontFamily: "Berkeley Mono, JetBrains Mono, ui-monospace, SF Mono, Menlo, monospace"
    fontSize: "13px"
    fontWeight: 400
    lineHeight: 1.4
    letterSpacing: "normal"
  meta:
    fontFamily: "Berkeley Mono, JetBrains Mono, ui-monospace, SF Mono, Menlo, monospace"
    fontSize: "11px"
    fontWeight: 400
    lineHeight: 1.4
    letterSpacing: "normal"
  label:
    fontFamily: "Berkeley Mono, JetBrains Mono, ui-monospace, SF Mono, Menlo, monospace"
    fontSize: "11px"
    fontWeight: 400
    lineHeight: 1.4
    letterSpacing: "0.12em"
rounded:
  sm: "2px"
  md: "6px"
  card: "8px"
  panel: "12px"
  full: "9999px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
components:
  button-primary:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.bg}"
    rounded: "{rounded.md}"
    padding: "0 12px"
    height: "32px"
  button-ghost:
    backgroundColor: "{colors.raised}"
    textColor: "{colors.fg-dim}"
    rounded: "{rounded.md}"
    padding: "0 12px"
    height: "32px"
  button-destructive:
    backgroundColor: "{colors.fail-wash}"
    textColor: "{colors.run-failed}"
    rounded: "{rounded.md}"
    padding: "0 12px"
    height: "32px"
  badge-neutral:
    backgroundColor: "transparent"
    textColor: "{colors.fg-dim}"
    rounded: "{rounded.md}"
    padding: "4px 10px"
  input-filter:
    backgroundColor: "{colors.bg}"
    textColor: "{colors.fg}"
    rounded: "{rounded.md}"
    padding: "4px 8px"
  table-row:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.fg}"
    padding: "10px 24px"
  table-row-selected:
    backgroundColor: "{colors.selected}"
    textColor: "{colors.fg}"
  table-row-selected-failed:
    backgroundColor: "{colors.fail-wash-selected}"
    textColor: "{colors.fg}"
  popover:
    backgroundColor: "{colors.raised}"
    textColor: "{colors.fg}"
    rounded: "{rounded.md}"
    padding: "0"
---

# Design System: workflow-platform-ui

## 1. Overview

**Creative North Star: an instrument for engineers, not a brochure.**

A tool for engineers: dense, immediate, driven from the keyboard. It
borrows Raycast's responsiveness and the technical restraint of Vercel's
Geist without copying either. Color is rare and deliberate; motion is
limited to state feedback; machine data reads in mono. Interaction speed
is the dominant design driver: when two designs conflict, the faster one
to operate wins.

Depth is **flat by default**. Hierarchy comes from a scale of tonal
surfaces (from the `bg` floor up to `raised`) and thin hairlines (`line`,
`line-strong`), never from ambient drop shadows. Every neutral is slightly
tinted toward the brand hue (cyan, hue 195): no pure grey, never `#000` or
`#fff`. The single teal accent is rationed to 10% or less of any surface:
its rarity is the message.

This system **explicitly rejects** (from PRODUCT.md): anything that looks
like a Linear clone; the generic SaaS dashboard (Bootstrap or Material
defaults, grids of identical cards, hero metrics, purple gradients); the
unreadable legacy tool (Jenkins, Airflow, old Grafana); over-designed
marketing fluff (glassmorphism, atmospheric gradients, gratuitous
animation).

**Key Characteristics:**
- Keyboard-first; every primary action in 2 keystrokes or fewer.
- Restrained color: tinted neutrals plus a single teal accent at 10% or less.
- Mono for ALL machine data (IDs, hashes, states, durations, YAML).
- Flat depth: tonal scale and hairlines, no ambient shadow.
- Restrained motion: state transitions only, never choreography.
- Color-blind-safe statuses: glyph, shape and label, never color alone.
- Honest density: the real state is shown, never hidden or decorated.

## 2. Colors

A palette dominated by cyan-tinted neutrals (hue 195), one rare teal
accent, and a semantic sub-palette for the states of Executions and Task
runs.

### Primary
- **Accent Teal** (`oklch(0.780 0.125 195)`, token `accent`): the rare
  signal. Reserved for visible focus, the active or selected state, the
  "live" indicator and the primary action (the Run button). Never
  decorative.
- **Accent Teal Dim** (`oklch(0.560 0.100 195)`, `accent-dim`): borders of
  accented elements (active filter chip, border ring).

### Neutral
A cyan-tinted tonal scale, from the floor up to the raised surface: it
carries depth.
- **Floor** (`oklch(0.165 0.006 195)`, `bg`): page background, never
  `#000`.
- **Surface** (`oklch(0.205 0.007 195)`): body of tables and content.
- **Raised** (`oklch(0.245 0.008 195)`): headers, filter bars, inputs,
  popovers.
- **Hover** (`oklch(0.275 0.010 195)`): row and control hover.
- **Selected** (`oklch(0.305 0.045 195)`): row selected from the keyboard
  (tinted teal: the selection reads without being the full accent). A
  failed or Killed row takes Fail Wash Selected instead.
- **Hairline** (`oklch(0.305 0.010 195)`, `line`): thin separators.
- **Hairline Strong** (`oklch(0.400 0.012 195)`, `line-strong`): header
  underlines, structural separators.
- **Foreground** (`0.955` / `0.790` / `0.635`, `fg` / `fg-dim` /
  `fg-mute`): primary text / body and secondary text / metadata and
  labels.
- **Fail Wash** (`oklch(0.210 0.030 25)`): whole-row tint for the FAILED
  and KILLED states (draws the eye without extra chrome).
- **Fail Wash Hover** (`oklch(0.260 0.040 25)`, `fail-wash-hover`): the
  Fail Wash under the pointer, so a failed row stays red on hover.
- **Fail Wash Selected** (`oklch(0.300 0.070 25)`, `fail-wash-selected`):
  a failed or Killed row selected from the keyboard. One step lighter
  than Fail Wash Hover, as Selected sits above Hover, so the row reads as
  both selected and failed, with or without focus.

### Tertiary
**Status sub-palette (color-blind safe by construction).** Its hues stay
away from the accent (195) so that "selected" never reads as "succeeded".
Color only reinforces a glyph and a mono label.
- **Running** `oklch(0.720 0.120 235)` (blue) · **Waiting**
  `oklch(0.780 0.120 75)` (amber) · **Success** `oklch(0.740 0.130 150)`
  (green) · **Failed** `oklch(0.660 0.180 25)` (red) · **Killed**
  `oklch(0.640 0.100 40)` (muted orange) · **Created/Pending**
  `oklch(0.700 0.018 195)` · **Skipped** `oklch(0.550 0.010 195)`.
- **Failed Strong** `oklch(0.720 0.150 25)` (`run-failed-strong`) ·
  **Killed Strong** `oklch(0.720 0.100 40)` (`run-killed-strong`): the
  Failed and Killed colours for text on a selected row, where the base
  colours fall below 4.5:1.

### Named Rules
**The Rationed Accent Rule.** One chromatic accent (teal 195), on 10% or
less of any given surface, and only for focus, active, selection, live and
the primary action. No second accent outside the status sub-palette. Its
rarity IS the message.

**The Tinted Neutral Rule.** No pure grey, never `#000` or `#fff`. Every
neutral is tinted toward hue 195 (chroma 0.006 to 0.045).

**The Selection-Keeps-Failure Rule.** Selecting a row never hides its
failure. A failed or Killed row selected from the keyboard takes
`fail-wash-selected`, every other row `selected`, and the row keeps that
background after focus leaves the list. Text on a selected row holds
4.5:1: secondary text in `fg-dim`, Failed and Killed text in
`run-failed-strong` and `run-killed-strong`.

## 3. Typography

**Display Font:** Berkeley Mono (fallback JetBrains Mono → ui-monospace →
SF Mono → Menlo → monospace).
**Body Font:** the same: mono carries everything.
**Label/Mono Font:** the same.

> A sans family (`Inter Variable …`) is still defined in the config for
> legacy compatibility but is **no longer used**: the body is set in
> `font-mono` globally (`index.css`).

**Character:** a single technical mono carries titles, UI chrome, body and
data. Character comes from the committed mono and a tight scale, not from
contrasting families.

### Hierarchy
- **Title** (600, 15px, ~1.2): page and identity title (`h1`).
- **Body** (400–500, 13px, ~1.4): primary row label, UI body.
- **Meta** (400, 11px, ~1.4, `tabular-nums`): metadata, durations,
  timestamps, middot separators.
- **Label** (400, 11px, `letter-spacing: 0.12em`, UPPERCASE): names a
  region: column labels, section, panel and group titles. A count beside a
  label uses Meta.
- **Mono-caption** (400, 10px): node subtypes, short hashes, and the
  uppercase tags that mark a state or an item (`read-only`, `live`,
  `current`, `new`, `sensitive`, `deprecated`).

### Named Rules
**The Mono-for-Truth Rule.** All data the system produces (IDs, hashes,
revision numbers, states, durations, timestamps, log lines, YAML) renders
in mono, with `tabular-nums` when numeric. Mono signals "this is system
truth".

**The Tight-Scale Rule.** The scale lives between 10px and 15px. Hierarchy
comes from weight (400/500/600) and foreground color
(`fg`/`fg-dim`/`fg-mute`), not from large size gaps. One exception: on a
touch screen a text field sets its text at 16px (`touch:text-xl`), because
iOS Safari zooms into a smaller field when it gets focus. The toolbars'
filter and search fields carry it.

## 4. Elevation

Depth is **flat by default**. No ambient drop shadow. The depth hierarchy
comes from (1) the scale of tonal surfaces, `bg` → `surface` → `raised` →
`hover` → `selected`, and (2) thin hairlines (`line`, `line-strong`). A
popover "floats" through its `raised` surface over `bg` plus a
`line-strong` hairline, never through a shadow.

### Shadow Vocabulary
One legacy shadow token, `elevated`, remains in the config. A single
landing-page component still uses it; no other component may, and no new
shadow token is added.

### Named Rules
**The Flat-By-Default Rule.** Surfaces are flat at rest. The only
"elevation" is a response to a state: the focus ring (`ring-2 ring-accent`)
and the tonal shift on hover and selection. No decorative shadow: a
popover rises through its `raised` surface plus a `line-strong` hairline,
not through `box-shadow`.

## 5. Components

### Buttons
- **Shape:** soft 6px corners (`rounded.md`), heights `h-7` (sm) / `h-8`
  (md, default) / `h-9` (lg); 28px square icon.
- **Primary:** teal accent fill (`{colors.accent}`), dark `bg` text; rare
  by design. `hover:brightness-110`.
- **Ghost (default):** `raised` surface plus a `line` hairline, `fg-dim`
  text; `hover:bg-hover hover:text-fg`.
- **Destructive:** `run-failed` text on `fail-wash` plus a hairline; no
  alpha.
- **Icon:** round (`rounded-full`), `raised` surface plus a hairline.
- **Focus:** `:focus-visible` → `ring-2 ring-accent` (never `outline:none`
  without a replacement).

### Chips (filters)
- `line` hairline and `fg-mute` text at rest; when active, a `selected`
  background, an `accent-dim` hairline and `accent` text. The accent only
  pays for the active chip.

### Cards / Containers
- **No cards.** Grouping is done with spacing, hairlines and tonal
  layering. Nested cards are always forbidden.

### Inputs / Fields
- **Style:** `bg` background, `line` hairline, 6px; `fg` text, `fg-mute`
  placeholder.
- **Focus:** `focus-within:border-accent-dim` (a border shift, no shadow).
  The Run panel's textarea switches to a `run-failed` border on a
  validation error.

### Navigation
- Persistent 220px left rail, `raised` surface, right `line` hairline,
  13px mono labels. Active item: `selected` background and `accent` text.
  Item at rest: `fg-mute` → `hover:bg-hover hover:text-fg`.
- Below 1024px the rail moves into a drawer behind a menu button. The
  button sits in a 48px top bar (`raised`, `line` hairline) that keeps the
  logo and the backend status in view. The drawer is the same rail over a
  `bg` scrim at 70%: no shadow, no motion. Esc, a tap outside or picking a
  page closes it.
- Page header: at least `h-16`, growing with its description so the title
  is never cut; `raised` surface, underlined with a `line` hairline.
- Toolbar: wraps when its items lack room. The counter and the freshness
  indicator move to the next line together; the filter keeps its width
  until it is alone on its line.
- Keyboard model on every page: `/` focuses the filter, ↑/↓ move
  through the rows, Enter opens (the row is an anchor), Esc leaves.

### Lists on a phone
- Below 768px the Executions list stacks each row: the status with the
  failure cause and the time on the right; the Workflow key in full; then
  the error on up to two lines, or the namespace and revision with the
  duration on the right. The header row keeps STATUS and STARTED.

### Status (signature)
Glyph, mono label and `run-*` color. **Color-blind safe by construction**:
removing all color leaves the state unambiguous (glyph and label). The
`animate-spin` spinner runs under `motion-safe` only.

### Run Panel (signature)
An inline popover with light dismiss (Esc, click outside, ×), **not a
modal**. `raised` surface, `line-strong` hairline, 6px, **no shadow**.
Anchored under the Run button. Optional JSON inputs are validated before
submission; the common path is "R then Enter", 2 keystrokes or fewer.

### DAG Node (signature)
A flat `surface` node with a `line` hairline, the plugin family's glyph
and a mono id. No state chroma in the definition (a static reading); the
`accent` ring only marks selection. Transitions are limited to
`border-color, filter`.

## 6. Do's and Don'ts

### Do:
- **Do** keep the teal accent rare: 10% or less of any surface; focus,
  active, selection, live and primary action only.
- **Do** render all machine data in mono (`tabular-nums` when numeric).
- **Do** stay flat: the tonal scale (`bg` → `surface` → `raised`) plus
  hairlines (`line`/`line-strong`) for depth.
- **Do** tint every neutral toward hue 195; never `#000` or `#fff`.
- **Do** make every status readable without color (glyph, shape and
  label) and respect `prefers-reduced-motion`.
- **Do** favor the keyboard: every primary action in 2 keystrokes or
  fewer, visible focus (`ring-2 ring-accent`).
- **Do** show status by exception: a default state (a Workflow being
  "enabled") is not shown; only the deviation ("disabled") surfaces.
- **Do** limit motion to state feedback (live-pulse 1.6s, node-pulse 2s,
  log-fade-in 200ms), never choreography.

### Don't:
- **Don't** look like a Linear clone (in visual direction, not just in
  primitives).
- **Don't** fall back on the generic SaaS dashboard: grids of identical
  cards, hero metrics, purple gradients, Bootstrap or Material defaults.
- **Don't** turn into a legacy tool: dirty grey, dense but unreadable, no
  hierarchy (Jenkins, Airflow, old Grafana).
- **Don't** add glassmorphism, atmospheric gradients, ambient shadows or
  gratuitous animation.
- **Don't** use cards or nest them; use hairlines and tonal layering
  instead.
- **Don't** introduce a second chromatic accent outside the status
  sub-palette, nor gradient text (`background-clip:text`).
- **Don't** use the legacy `elevated` shadow token or add new shadow
  tokens.
- **Don't** decorate: an element that neither speeds up a task nor
  clarifies a state is removed.
