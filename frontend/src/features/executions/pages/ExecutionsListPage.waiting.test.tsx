import { act, screen, within } from '@testing-library/react';
import { expect, test, vi } from 'vitest';

import { EXECUTION_COLUMNS } from '@/features/executions/components/grid';
import { anExecution } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const EXECUTIONS = '/api/v1/executions';

test('shouldShowHowLongAQueuedExecutionHasWaitedWithNoDurationAndTurnAmberPastTwoMinutes', async () => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 14, 0, 0) });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [aQueuedExecution({ createdAt: december(8, 13, 58, 10) })]);
  await openTheList();

  const row = screen.getByRole('link', { name: /queued 1m/ });
  expect(cell(row, 'Started').textContent).toBe('queued 1m');
  expect(cell(row, 'Duration').textContent).toBe('-');
  expect(isAmber(within(row).getByText('queued 1m'))).toBe(false);

  await passTime(15_000);

  expect(isAmber(within(row).getByText('queued 2m'))).toBe(true);
  expect(row.getAttribute('aria-label')).toContain('queued 2m');
});

test('shouldShowWhenASuspendedExecutionResumesAndTurnAmberMoreThanTwoMinutesPastIt', async () => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 14, 4, 0) });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [aSuspendedExecution({ resumesAt: december(8, 14, 5) })]);
  await openTheList();

  const row = screen.getByRole('link', { name: /suspended, resumes today 14:05/ });
  const started = cell(row, 'Started');
  within(started).getByText('suspended');
  expect(isAmber(within(started).getByText('resumes today 14:05'))).toBe(false);

  await passTime(2 * 60_000 + 54_500);
  expect(isAmber(within(started).getByText('resumes today 14:05'))).toBe(false);

  await passTime(10_000);
  expect(isAmber(within(started).getByText('overdue since today 14:05'))).toBe(true);
  expect(row.getAttribute('aria-label')).toContain('suspended, overdue since today 14:05');
});

test('shouldNameTheDayOfAResumeTimeWithinSixDaysAndTheDateBeyond', async () => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 14, 0, 0) });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    aSuspendedExecution({ id: 'exec-tomorrow', resumesAt: december(9, 14, 5) }),
    aSuspendedExecution({ id: 'exec-in-six-days', resumesAt: december(14, 9, 30) }),
    aSuspendedExecution({ id: 'exec-in-seven-days', resumesAt: december(15, 0, 0) }),
    aSuspendedExecution({ id: 'exec-overdue-since-yesterday', resumesAt: december(7, 23, 50) }),
  ]);
  await openTheList();

  const rows = screen.getAllByRole('link', { name: /suspended/ });
  expect(rows.map((row) => cell(row, 'Started').lastChild?.textContent)).toEqual([
    'resumes Wed 14:05',
    'resumes Mon 09:30',
    'resumes 15 Dec 00:00',
    'overdue since Mon 23:50',
  ]);
});

test('shouldShowTheStartTimeRatherThanQueuedWhenACreatedExecutionHasAlreadyStarted', async () => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 14, 0, 0) });
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({
      state: 'CREATED',
      createdAt: december(8, 13, 40),
      startedAt: december(8, 13, 48),
      endedAt: null,
    }),
  ]);
  await openTheList();

  const row = screen.getByRole('link', { name: /started 12m ago/ });
  expect(cell(row, 'Started').textContent).toBe('12m ago');
  expect(isAmber(cell(row, 'Started'))).toBe(false);
});

function aQueuedExecution(overrides: Parameters<typeof anExecution>[0]) {
  return anExecution({ state: 'CREATED', startedAt: null, endedAt: null, ...overrides });
}

function aSuspendedExecution(overrides: Parameters<typeof anExecution>[0]) {
  return anExecution({
    state: 'CREATED',
    startedAt: december(8, 13, 5),
    endedAt: null,
    createdAt: december(8, 13, 5),
    ...overrides,
  });
}

function december(day: number, hours: number, minutes: number, seconds = 0) {
  return new Date(2026, 11, day, hours, minutes, seconds).toISOString();
}

async function openTheList() {
  renderApp('/executions');
  await passTime(500);
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}

function cell(row: HTMLElement, column: (typeof EXECUTION_COLUMNS)[number]) {
  const found = row.children[EXECUTION_COLUMNS.indexOf(column)];
  if (!(found instanceof HTMLElement)) throw new Error(`The row has no ${column} cell`);
  return found;
}

function isAmber(element: HTMLElement) {
  return element.classList.contains('text-run-waiting');
}
