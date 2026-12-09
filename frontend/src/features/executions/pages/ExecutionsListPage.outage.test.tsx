import { act, screen } from '@testing-library/react';
import { beforeEach, expect, test, vi } from 'vitest';

import { anExecution, listedExecutionIds } from '@/features/executions/testing';
import { type ApiRequest, fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';
import { backendStatus } from '@/test/sidebar';

const EXECUTIONS = '/api/v1/executions';
const REFRESH_MS = 5_000;

beforeEach(() => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 12, 0, 0) });
});

test('shouldKeepTheRowsAndSwitchTheBannerAndTheSidebarTogetherAfterTwoFailedRefreshes', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  await openTheList();

  api.get(EXECUTIONS, unavailable);
  await passTime(REFRESH_MS);
  expect(banner()).toBeNull();
  expect(backendStatus()).toBe('backend connected');
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-1']);
  expect(banner()?.textContent).toContain("Can't reach the API \u00b7 retrying every 5s");
  expect(backendStatus()).toBe('backend unreachable');
  expect(freshness()).toBe('stale since 12:00:00');
});

test('shouldRefreshAtOnceWhenRetryNowIsClicked', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  const { user } = await openTheList();
  api.get(EXECUTIONS, unavailable);
  await passTime(2 * REFRESH_MS);
  const sent = listRequests(api.requests).length;

  await user.click(screen.getByRole('button', { name: 'Retry now' }));

  expect(listRequests(api.requests)).toHaveLength(sent + 1);
});

test('shouldClearTheBannerAndRestoreTheSidebarTogetherAfterASuccessfulRefresh', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  await openTheList();
  api.get(EXECUTIONS, unavailable);
  await passTime(2 * REFRESH_MS);

  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-2' }), anExecution({ id: 'exec-1' })]);
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-2', 'exec-1']);
  expect(banner()).toBeNull();
  expect(backendStatus()).toBe('backend connected');
  expect(freshness()).toBe('up to date');
});

test('shouldOfferRetryNowAndMentionNoPortWhenNothingCouldBeLoaded', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, unavailable);
  const { user } = await openTheList();

  expect(screen.getByText("Can't reach the API")).toBeTruthy();
  expect(document.body.textContent).not.toMatch(/:\d{4}\b/);
  expect(backendStatus()).toBe('backend unreachable');

  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  await user.click(screen.getByRole('button', { name: 'Retry now' }));
  await passTime(500);

  expect(listedExecutionIds()).toEqual(['exec-1']);
  expect(backendStatus()).toBe('backend connected');
});

test('shouldKeepTheErrorScreenWhileTheNextRefreshRuns', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, unavailable);
  await openTheList();

  api.get(EXECUTIONS, () => new Promise(() => {}));
  await passTime(REFRESH_MS + 2_000);

  expect(screen.getByText("Can't reach the API")).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Retrying...' })).toBeTruthy();
});

async function openTheList() {
  const view = renderApp('/executions');
  await passTime(500);
  return view;
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}

function unavailable() {
  return new Response(null, { status: 503 });
}

function banner() {
  return screen.queryByRole('alert');
}

function freshness() {
  return screen.getByRole('status').textContent;
}

function listRequests(requests: ApiRequest[]) {
  return requests.filter((request) => request.url.pathname === EXECUTIONS);
}
