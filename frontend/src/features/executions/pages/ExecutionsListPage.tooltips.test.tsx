import { act, screen, within } from '@testing-library/react';
import { afterAll, expect, test, vi } from 'vitest';

import { anExecution } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

vi.hoisted(() => vi.stubEnv('TZ', 'Europe/Paris'));
afterAll(() => vi.unstubAllEnvs());

const EXECUTIONS = '/api/v1/executions';
const LONG_KEY = 'reconcile-billing-ledger-against-payment-provider-settlements';

test('shouldShowTheStartTimeInLocalTimeWithUtcBesideItWhenTheRowIsFocused', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T13:08:00Z') });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({ startedAt: '2026-12-08T12:55:35Z', endedAt: '2026-12-08T12:55:40Z' }),
  ]);
  const { row } = await openTheListAt('greet');

  await focus(row);
  await passTime(250);
  expect(shownTooltips()).toEqual([]);

  await passTime(50);
  expect(shownTooltips()).toEqual(['Tue 8 Dec 2026, 13:55:35 (12:55:35 UTC)']);
  expect(row.querySelector('[title]')).toBeNull();
});

test('shouldShowTheFullWorkflowKeyWhenTheRowIsFocusedOnlyIfTheKeyIsTruncated', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T13:08:00Z') });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({ id: 'exec-long', workflowKey: LONG_KEY }),
    anExecution({ id: 'exec-short', workflowKey: 'greet' }),
  ]);
  const { row: longRow } = await openTheListAt(LONG_KEY);
  const shortRow = rowOf('greet');
  makeTruncated(within(longRow).getByText(LONG_KEY));

  await focus(longRow);
  await passTime(300);
  expect(shownTooltips()).toContain(LONG_KEY);

  await focus(shortRow);
  await passTime(300);
  expect(shownTooltips()).toEqual(['Tue 8 Dec 2026, 13:00:00 (12:00:00 UTC)']);
});

test('shouldShowTheFullWorkflowKeyOnHoverOnlyIfItIsTruncated', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T13:08:00Z') });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({ id: 'exec-long', workflowKey: LONG_KEY }),
    anExecution({ id: 'exec-short', workflowKey: 'greet' }),
  ]);
  const { row: longRow, user } = await openTheListAt(LONG_KEY);
  makeTruncated(within(longRow).getByText(LONG_KEY));

  await user.hover(within(rowOf('greet')).getByText('greet'));
  await passTime(300);
  expect(shownTooltips()).toEqual([]);

  await user.hover(within(longRow).getByText(LONG_KEY));
  await passTime(300);
  expect(shownTooltips()).toEqual([LONG_KEY]);
});

test('shouldSpellOutTheTimeAQueuedOrSuspendedExecutionShowsInItsStartedTooltip', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T13:10:00Z') });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({
      workflowKey: 'queued',
      state: 'CREATED',
      createdAt: '2026-12-08T12:51:02Z',
      startedAt: null,
      endedAt: null,
    }),
    aSuspendedExecution({ workflowKey: 'resumes-soon', resumesAt: '2026-12-08T13:15:00Z' }),
    aSuspendedExecution({ workflowKey: 'overdue', resumesAt: '2026-12-08T13:05:00Z' }),
  ]);
  await openTheListAt('queued');

  expect(await tooltipsOfFocused(rowOf('queued'))).toEqual([
    'queued since Tue 8 Dec 2026, 13:51:02 (12:51:02 UTC)',
  ]);
  expect(await tooltipsOfFocused(rowOf('resumes-soon'))).toEqual([
    'resumes Tue 8 Dec 2026, 14:15:00 (13:15:00 UTC)',
  ]);
  expect(await tooltipsOfFocused(rowOf('overdue'))).toEqual([
    'overdue since Tue 8 Dec 2026, 14:05:00 (13:05:00 UTC)',
  ]);
});

test('shouldCloseTheRowsTooltipsOnEscapeAndKeepTheRowFocused', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T13:08:00Z') });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution({ workflowKey: LONG_KEY })]);
  const { row, user } = await openTheListAt(LONG_KEY);
  makeTruncated(within(row).getByText(LONG_KEY));
  await focus(row);
  await passTime(300);
  expect(shownTooltips()).toHaveLength(2);

  await user.keyboard('{Escape}');

  expect(shownTooltips()).toEqual([]);
  expect(document.activeElement).toBe(row);
});

function aSuspendedExecution(overrides: Parameters<typeof anExecution>[0]) {
  return anExecution({
    state: 'CREATED',
    createdAt: '2026-12-08T12:05:00Z',
    startedAt: '2026-12-08T12:05:00Z',
    endedAt: null,
    ...overrides,
  });
}

async function openTheListAt(workflowKey: string) {
  const { user } = renderApp('/executions');
  await passTime(500);
  return { row: rowOf(workflowKey), user };
}

function rowOf(workflowKey: string) {
  return screen.getByRole('link', { name: new RegExp(`^${workflowKey},`) });
}

function makeTruncated(element: HTMLElement) {
  Object.defineProperty(element, 'clientWidth', { configurable: true, value: 200 });
  Object.defineProperty(element, 'scrollWidth', { configurable: true, value: 480 });
}

async function tooltipsOfFocused(row: HTMLElement) {
  await focus(row);
  await passTime(300);
  return shownTooltips();
}

function focus(element: HTMLElement) {
  return act(() => element.focus());
}

function shownTooltips() {
  return screen.queryAllByRole('tooltip').map((tooltip) => tooltip.textContent);
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}
