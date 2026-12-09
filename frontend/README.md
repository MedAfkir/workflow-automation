# Frontend

Web UI for the workflow platform: React 18, TypeScript, Vite, Tailwind CSS, TanStack Query,
React Router, Zustand and React Flow.

## Requirements

- Node.js 22.12 or later (CI runs on Node 24)
- pnpm 11, pinned in `package.json` (`packageManager`), so `corepack enable` installs the right one

## Run it

```bash
cd frontend
corepack enable
pnpm install
pnpm dev
```

The dev server listens on http://localhost:5173 and proxies `/api` to the backend on
http://localhost:8080.

Without a backend, start the demo mode instead. It serves the data from `src/mocks` and every
write (create, run, rotate, delete) fails with a read-only error:

```bash
pnpm dev:demo
```

Production build (output in `dist/`) and local preview of that build:

```bash
pnpm build
pnpm preview
```

## Formatting and linting

Prettier formats the code, ESLint checks it. Both run on the whole `frontend` folder.

| Command             | What it does                                                 |
| ------------------- | ------------------------------------------------------------ |
| `pnpm format`       | Reformat every file with Prettier                            |
| `pnpm format:check` | Fail if a file is not formatted                              |
| `pnpm lint`         | Run ESLint, fails on any error or warning                    |
| `pnpm lint:fix`     | Run ESLint and apply the automatic fixes (import order, ...) |
| `pnpm fix`          | `lint:fix` then `format`, the one to run before committing   |
| `pnpm typecheck`    | Run the TypeScript compiler without emitting                 |
| `pnpm check`        | `typecheck` + `lint` + `format:check`, as CI runs it         |
| `pnpm test`         | Run the tests once with Vitest, as CI runs it                |

To work on a single file:

```bash
pnpm exec prettier --write src/features/workflows/pages/WorkflowsListPage.tsx
pnpm exec eslint --fix src/features/workflows/pages/WorkflowsListPage.tsx
```

In VS Code, install the Prettier and ESLint extensions and enable format on save; both pick up
the project configuration (`.prettierrc.json`, `eslint.config.js`).

## Tests

`pnpm test` runs every `*.test.ts(x)` file under `src/` once, in jsdom. While working,
`pnpm exec vitest` reruns the affected tests on each save, and
`pnpm exec vitest run src/features/executions` runs one folder.

### Page tests

A page test opens a page at its address and checks what a user sees there. Only the network is
faked: the page's components, queries and `api.ts` run as they do in the app. The test sits next
to its page (`pages/ExecutionsListPage.test.tsx`).

```tsx
test('shouldListTheExecutionsTheApiReturnsInTheOrderReturned', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => [
    anExecution({ id: 'exec-newest' }),
    anExecution({ id: 'exec-oldest' }),
  ]);

  renderApp('/executions');

  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-newest', 'exec-oldest']));
});
```

- `renderApp(url)` (`src/test/renderApp.tsx`) renders the app's routes at `url`, sidebar
  included, with a fresh query client configured like the app's and a fresh backend status. It
  returns Testing Library's render result plus `user`, a user-event instance for clicks and
  typing.
- The app runs on jsdom's browser history, as it runs on the browser's: `location` holds the
  address, `history.length` counts the history steps, and `history.back()` is the Back button.
  The history is shared by the tests of one file, so count steps from the test's start.
- `fakeApi()` (`src/test/fakeApi.ts`) replaces `fetch` for one test. `api.get(path, handler)`
  answers every GET on `path`, whatever its query string; calling it again for the same path
  changes the next answers. The handler receives `{ method, url }` and:
  - returns a value, sent as JSON with status 200;
  - returns a `Response`, sent as is: `new Response(null, { status: 503 })`;
  - throws, for a network failure: `throw new TypeError('Failed to fetch')`;
  - returns `new Promise(() => {})` for a request that never answers, until the page aborts it.

  `api.requests` lists the requests received, in order, each with its full URL. A request with no
  handler fails the test.

- jsdom has no `ResizeObserver`, no `scrollIntoView` and no `EventSource`. `src/test/setup.ts`
  provides a `ResizeObserver` that never reports, so React Flow canvases render, and a
  `scrollIntoView` that does nothing, so the arrow keys move through a table's rows.
  `fakeApi()` provides an `EventSource` that never sends, so an Execution's log stream stays
  empty.
- jsdom has no `matchMedia` either. `src/test/setup.ts` provides one that answers the window-width
  queries for a 1280px window. `resizeWindow(390)` (`src/test/windowWidth.ts`), called before
  `renderApp`, renders the page in a narrower window until the test ends.

- A feature's `testing.ts` holds its test builders and screen readers. In `executions`,
  `anExecution()` builds one item of the list API's answer and `listedExecutionIds()` reads the
  listed Executions from top to bottom.
- `backendStatus()` (`src/test/sidebar.ts`) reads the sidebar's status line: `backend connected`,
  `backend unreachable`, `connecting...` or `demo data`.
- Find things on the screen the way a user does: by role, label or text, never by class name.
- Name tests `should<Behaviour>[When<Condition>]`, as in the backend.

### Demo mode

The app reads `VITE_DEMO` once, when it loads. A demo test file sets it before any import and
holds only demo tests (`ExecutionsListPage.demo.test.tsx`):

```ts
vi.hoisted(() => vi.stubEnv('VITE_DEMO', 'true'));
```

### Fake timers

Timers are real unless a test calls `vi.useFakeTimers()`, and real again after each test. With
fake timers on:

- `await vi.advanceTimersByTimeAsync(5_000)` moves the clock and runs what falls due, such as the
  list's 5s refresh. `vi.setSystemTime(...)` sets the time `Date.now()` returns.
- `waitFor`, `findBy*` and `user` move the fake clock while they wait, so they work unchanged.
  Testing Library only knows how to do that under Jest: `src/test/setup.ts` gives it a
  `jest.advanceTimersByTime` that moves Vitest's clock.
- To read a state set by the last thing that fell due, move the clock inside `act`:
  `await act(() => vi.advanceTimersByTimeAsync(5_000))`. React's scheduler keeps the real timers it
  found when it loaded, so without `act` the last update may not be on screen yet.
- An answer to a refresh lands a millisecond after the tick that sent it. Check between ticks: the
  freshness tests open the list, then let 500 ms pass before counting in steps of 5s.
- `hidePage()`, `showPage()` and `blurPage()` (`src/test/pageVisibility.ts`) change what the page
  reports about its visibility and focus, then fire the matching event.

## Project layout

```
src/
  main.tsx              entry point
  app/                  routes, providers, query client, layout (AppShell, Sidebar)
  features/
    <feature>/
      api.ts            wire types, adapters, fetch functions (no React)
      queries.ts        query keys, useQuery / useMutation hooks
      types.ts          domain types
      pages/            route components: read params, load data, handle loading / error / 404
      components/       UI of the feature, data comes in through props
      hooks/ lib/       feature-only hooks and pure helpers, when needed
      index.ts          public API of the feature
      testing.ts        builders and screen readers for the feature's page tests
  shared/
    api/                fetch client, ApiError, backend status
    ui/                 Button, Badge, Kbd, PageHeader, Toolbar, ChipGroup, SearchField, Table, States
    filter/             filter query language and FilterInput
    hooks/              useHotkeys, useRovingFocus, useFocusTrap, useRefreshingQuery, useMediaQuery
    lib/                cn, formatters, env flags, the shared 1s clock
  mocks/                demo data, only used when VITE_DEMO=true
  styles/               Tailwind entry, design tokens, React Flow overrides
  test/                 page-test setup: renderApp, fakeApi, pageVisibility, sidebar, windowWidth,
                        jsdom setup
```

Features: `executions`, `workflows`, `editor`, `namespaces`, `plugins`, `secrets`, `landing`.

## Conventions

### Files and naming

- Folders in kebab-case, components in `PascalCase.tsx`, hooks in `useSomething.ts`, everything
  else in `camelCase.ts`.
- Named exports only. Default exports are reserved for config files.
- A page is named `<Thing>Page` and lives in `pages/`. The view it renders lives in `components/`.

### Imports and boundaries

- Use the `@/` alias for anything outside the current folder, including inside a feature
  (`@/features/executions/lib/state`). `./` is fine for direct siblings. `../../` is rejected:
  relative imports must stay inside the feature.
- Each feature exposes a public surface in its `index.ts`. Prefer it when importing another
  feature (`@/features/executions`); deep imports are allowed but couple you to its layout.
- `shared/` never imports from `app/`, `features/` or `mocks/`. Features never import from `app/`.
- Imports are sorted automatically (`pnpm lint:fix`): packages, then `@/`, then relative.

### Data

- `api.ts` turns the backend payloads into domain types. Components never call `fetch`.
- Every query key comes from the key factory of the feature (`workflowKeys.detail(id)`, ...).
- Writes go through `useMutation` hooks that invalidate the affected keys; no manual `refetch()`.
- Live data polls through `refetchInterval`: the executions list every 5s, an execution detail
  every 2s while it is `CREATED` or `RUNNING` (the dispatcher's own poll interval), then stops.
- The Executions list page loads through `useRefreshingQuery` (`src/shared/hooks`): a refresh
  every 5s, paused only while the page is hidden, one at once when it is shown again, no retry, a
  5s timeout per request, and a freshness state (up to date, updating, stale since) for the page
  to show, read from the backend status.
- Every request through `shared/api/client.ts` feeds the backend status
  (`shared/api/backendStatus.ts`). A network error, a 5xx or no answer within 5s is a failure; any
  other answer, a 4xx included, shows the backend is reachable. Two failures in a row make it
  unreachable, and so does the first failure before anything is known or right after the list's
  tab is shown again. The sidebar shows this status on every page; on the list, the freshness
  indicator, the outage banner and the error screen read the same status, so they switch together.
- Pages show real errors with `ErrorState`. Mock data only exists in demo mode.

### Styling

- Colors are CSS variables declared in `src/styles/index.css` and exposed as Tailwind colors
  (`cmd-*`, `run-*`), opacity modifiers included (`bg-cmd-bg/40`).
- Font sizes use the project scale instead of arbitrary values:

  | Class       | Size |
  | ----------- | ---- |
  | `text-3xs`  | 9px  |
  | `text-2xs`  | 10px |
  | `text-xs`   | 11px |
  | `text-sm`   | 12px |
  | `text-base` | 13px |
  | `text-md`   | 14px |
  | `text-lg`   | 15px |
  | `text-xl`   | 16px |

  `text-xl` is only for a text field on a touch screen (`touch:text-xl`): iOS Safari zooms into a
  smaller field when it gets focus.

- `touch:` applies on touch screens, `@media (pointer: coarse)` (a plugin in
  `tailwind.config.ts`).
- Narrow windows: below 1024px (`NARROW_WINDOW`, Tailwind's `lg`) the sidebar moves into a drawer
  behind a menu button; below 768px (`PHONE_WINDOW`, `md`) the Executions list stacks its rows. Both
  queries are in `shared/lib/windowWidth.ts`. Read them with `useMediaQuery` only where the markup
  changes; use Tailwind's `md:` and `lg:` for the rest.
- Compose class names with `cn()` and declare component variants with `cva`. Prettier sorts the
  Tailwind classes.

### Code style

- Prettier settings: single quotes, semicolons, trailing commas, 100 columns, LF line endings.
- No comments in the code, and ASCII characters only (`-`, `...`, `->`).
