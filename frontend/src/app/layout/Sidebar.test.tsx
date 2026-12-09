import { act } from '@testing-library/react';
import { beforeEach, expect, test, vi } from 'vitest';

import { anExecutionDetail } from '@/features/executions/testing';
import { type ApiRequest, fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';
import { backendStatus } from '@/test/sidebar';

const EXECUTION = '/api/v1/executions/exec-1';
const POLL_MS = 2_000;
const RETRY_MS = 1_000;

beforeEach(() => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 12, 0, 0) });
});

test('shouldSayConnectingUntilTheFirstRequestIsAnswered', async () => {
  const api = fakeApi();
  let answer: (execution: unknown) => void = () => {};
  api.get(EXECUTION, () => new Promise((resolve) => (answer = resolve)));
  renderApp('/executions/exec-1');
  await passTime(500);
  expect(backendStatus()).toBe('connecting...');

  await act(() => answer(aRunningExecution()));
  await passTime(100);

  expect(backendStatus()).toBe('backend connected');
});

test('shouldSayUnreachableAfterTwoFailedRequestsInARowOnAnyPage', async () => {
  const api = fakeApi();
  api.get(EXECUTION, aRunningExecution);
  renderApp('/executions/exec-1');
  await passTime(500);

  api.get(EXECUTION, unavailable);
  await passTime(POLL_MS);
  expect(executionRequests(api.requests)).toHaveLength(2);
  expect(backendStatus()).toBe('backend connected');
  await passTime(RETRY_MS);

  expect(executionRequests(api.requests)).toHaveLength(3);
  expect(backendStatus()).toBe('backend unreachable');
});

test('shouldSayConnectedAgainOnceARequestIsAnswered', async () => {
  const api = fakeApi();
  api.get(EXECUTION, aRunningExecution);
  renderApp('/executions/exec-1');
  await passTime(500);
  api.get(EXECUTION, unavailable);
  await passTime(POLL_MS + RETRY_MS);
  expect(backendStatus()).toBe('backend unreachable');

  api.get(EXECUTION, aRunningExecution);
  await passTime(2 * RETRY_MS);

  expect(backendStatus()).toBe('backend connected');
});

test('shouldCountARequestWithNoAnswerWithinFiveSecondsAsFailed', async () => {
  const api = fakeApi();
  api.get(EXECUTION, () => new Promise(() => {}));
  renderApp('/executions/exec-1');

  await passTime(4_900);
  expect(backendStatus()).toBe('connecting...');
  await passTime(100);

  expect(backendStatus()).toBe('backend unreachable');
});

test('shouldCountAnAnswerWithAnErrorStatusBelow500AsAnswered', async () => {
  const api = fakeApi();
  api.get(EXECUTION, () => new Response(null, { status: 404 }));
  renderApp('/executions/exec-1');

  await passTime(500 + RETRY_MS);

  expect(executionRequests(api.requests)).toHaveLength(2);
  expect(backendStatus()).toBe('backend connected');
});

function aRunningExecution() {
  return anExecutionDetail({ id: 'exec-1', state: 'RUNNING' });
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}

function unavailable() {
  return new Response(null, { status: 503 });
}

function executionRequests(requests: ApiRequest[]) {
  return requests.filter((request) => request.url.pathname === EXECUTION);
}
