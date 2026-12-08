import { onlineManager } from '@tanstack/react-query';
import { act, screen } from '@testing-library/react';
import { beforeEach, expect, onTestFinished, test, vi } from 'vitest';

import { anExecution, listedExecutionIds } from '@/features/executions/testing';
import { type ApiRequest, fakeApi } from '@/test/fakeApi';
import { blurPage, hidePage, showPage } from '@/test/pageVisibility';
import { renderApp } from '@/test/renderApp';

const EXECUTIONS = '/api/v1/executions';
const WORKFLOWS = '/api/v1/workflows';
const REFRESH_MS = 5_000;

beforeEach(() => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 12, 0, 0) });
});

test('shouldSayUpToDateWhileRefreshesSucceed', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();

  await passTime(2 * REFRESH_MS);

  expect(listRequests(api.requests)).toHaveLength(3);
  expect(freshness()).toBe('up to date');
});

test('shouldKeepTheTableAndStayUpToDateAfterAnIsolatedFailedRefresh', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  await openTheList();

  api.get(EXECUTIONS, unavailable);
  await passTime(REFRESH_MS);
  api.get(EXECUTIONS, () => [anExecution({ id: 'exec-1' })]);
  await passTime(REFRESH_MS);
  api.get(EXECUTIONS, unavailable);
  await passTime(REFRESH_MS);

  expect(listRequests(api.requests)).toHaveLength(4);
  expect(freshness()).toBe('up to date');
  expect(listedExecutionIds()).toEqual(['exec-1']);
});

test('shouldSayStaleSinceTheLastSuccessAfterTwoFailedRefreshesInARow', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();
  await passTime(REFRESH_MS);

  api.get(EXECUTIONS, unavailable);
  await passTime(REFRESH_MS);
  expect(freshness()).toBe('up to date');
  await passTime(REFRESH_MS);

  expect(freshness()).toBe('stale since 12:00:05');
});

test('shouldCountARefreshWithNoAnswerAsFailedAfterFiveSeconds', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();
  api.get(EXECUTIONS, unavailable);
  await passTime(REFRESH_MS);

  api.get(EXECUTIONS, () => new Promise(() => {}));
  await passTime(REFRESH_MS + 4_000);
  expect(freshness()).toBe('up to date');
  await passTime(1_000);

  expect(freshness()).toBe('stale since 12:00:00');
});

test('shouldNotRefreshWhileThePageIsHidden', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();

  hidePage();
  await passTime(12 * REFRESH_MS);

  expect(listRequests(api.requests)).toHaveLength(1);
});

test('shouldKeepRefreshingWhileThePageIsVisibleWithoutFocus', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();

  blurPage();
  await passTime(2 * REFRESH_MS);

  expect(listRequests(api.requests)).toHaveLength(3);
});

test('shouldRefreshAtOnceAndSayUpdatingWhenThePageBecomesVisible', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();
  hidePage();
  await passTime(12 * REFRESH_MS);
  let answer: (executions: unknown) => void = () => {};
  api.get(EXECUTIONS, () => new Promise((resolve) => (answer = resolve)));

  showPage();
  await passTime(500);
  expect(listRequests(api.requests)).toHaveLength(2);
  expect(freshness()).toBe('updating...');

  await act(() => answer([anExecution()]));
  await passTime(500);
  expect(freshness()).toBe('up to date');
});

test('shouldSayStaleAtOnceWhenTheFirstRefreshAfterBecomingVisibleFails', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();
  hidePage();
  await passTime(12 * REFRESH_MS);
  api.get(EXECUTIONS, unavailable);

  showPage();
  await passTime(500);

  expect(listRequests(api.requests)).toHaveLength(2);
  expect(freshness()).toBe('stale since 12:00:00');
});

test('shouldSayUpdatingWhenTheListReopensOnCachedDataUntilItsRefreshAnswers', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  api.get(WORKFLOWS, () => []);
  const { user } = await openTheList();
  await user.click(screen.getByRole('link', { name: 'Namespaces' }));
  await passTime(2 * REFRESH_MS);
  let answer: (executions: unknown) => void = () => {};
  api.get(EXECUTIONS, () => new Promise((resolve) => (answer = resolve)));

  await user.click(screen.getByRole('link', { name: 'Executions' }));
  expect(freshness()).toBe('updating...');

  await act(() => answer([anExecution()]));
  await passTime(500);
  expect(freshness()).toBe('up to date');
});

test('shouldSayStaleAtOnceWhenTheFirstRefreshAfterReopeningTheListFails', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  api.get(WORKFLOWS, () => []);
  const { user } = await openTheList();
  await user.click(screen.getByRole('link', { name: 'Namespaces' }));
  await passTime(2 * REFRESH_MS);
  api.get(EXECUTIONS, unavailable);

  await user.click(screen.getByRole('link', { name: 'Executions' }));
  await passTime(500);

  expect(freshness()).toBe('stale since 12:00:00');
});

test('shouldCountRefreshesAsFailedWhileTheBrowserIsOffline', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [anExecution()]);
  await openTheList();

  goOffline();
  api.get(EXECUTIONS, () => {
    throw new TypeError('Failed to fetch');
  });
  await passTime(2 * REFRESH_MS);

  expect(freshness()).toBe('stale since 12:00:00');
});

async function openTheList() {
  const view = renderApp('/executions');
  await passTime(500);
  return view;
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}

function goOffline() {
  onTestFinished(() => onlineManager.setOnline(true));
  act(() => {
    window.dispatchEvent(new Event('offline'));
  });
}

function unavailable() {
  return new Response(null, { status: 503 });
}

function freshness() {
  return screen.getByRole('status').textContent;
}

function listRequests(requests: ApiRequest[]) {
  return requests.filter((request) => request.url.pathname === EXECUTIONS);
}
