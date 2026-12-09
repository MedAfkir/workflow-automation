import { act, screen, waitFor, within } from '@testing-library/react';
import type { UserEvent } from '@testing-library/user-event';
import { expect, test, vi } from 'vitest';

import { anExecution, listedExecutionIds, listRequestsParams } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const GREET_GREEN_AND_SYNC = [
  anExecution({ id: 'exec-greet', workflowKey: 'greet', state: 'FAILED' }),
  anExecution({ id: 'exec-green', workflowKey: 'green', state: 'SUCCESS' }),
  anExecution({ id: 'exec-sync', workflowKey: 'sync', state: 'FAILED' }),
];
const EVERY_EXECUTION = ['exec-greet', 'exec-green', 'exec-sync'];
const NO_MATCHES = 'No runs match these filters';

test('shouldSendEachFilterKeyAndTheFreeTextToTheApi', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => []);
  const { user } = renderApp('/executions');

  // Pasted, not typed: each typed key re-renders the page, and 96 of them can outrun the test's
  // five seconds under a full run.
  await user.click(await screen.findByRole('combobox', { name: 'Filter executions' }));
  await user.paste(
    'state:FAILED state:KILLED workflow:gre namespace:prod trigger:WEBHOOK execution:7f3a sync',
  );
  await user.keyboard('{Enter}');

  await waitFor(() =>
    expect(listRequestsParams(api.requests).at(-1)).toEqual({
      state: ['FAILED', 'KILLED'],
      workflow: ['gre'],
      namespace: ['prod'],
      trigger: ['WEBHOOK'],
      execution: ['7f3a'],
      search: ['sync'],
      limit: ['50'],
    }),
  );
});

test('shouldSendRepeatedValuesAndSeveralWordsAsTyped', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => []);
  const { user } = renderApp('/executions');

  await user.type(
    await screen.findByRole('combobox', { name: 'Filter executions' }),
    'workflow:greet workflow:sync billing sync{Enter}',
  );

  await waitFor(() =>
    expect(listRequestsParams(api.requests).at(-1)).toEqual({
      workflow: ['greet sync'],
      search: ['billing sync'],
      limit: ['50'],
    }),
  );
});

test('shouldListTheRowsTheApiReturnsWithoutFilteringThemAgain', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', ({ url }) =>
    url.searchParams.has('workflow')
      ? [anExecution({ id: 'exec-nightly', workflowKey: 'nightly' })]
      : [anExecution({ id: 'exec-greet', workflowKey: 'greet' })],
  );
  const { user } = renderApp('/executions');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-greet']));

  await user.type(
    screen.getByRole('combobox', { name: 'Filter executions' }),
    'workflow:greet{Enter}',
  );

  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-nightly']));
});

test('shouldSayTheCountCoversAllHistory', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => GREET_GREEN_AND_SYNC);

  renderApp('/executions');

  expect(await screen.findByText('3 executions \u00b7 all history')).toBeDefined();
});

test('shouldRead50PlusWhenTheApiReturnsAsManyExecutionsAsTheLimit', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () =>
    Array.from({ length: 50 }, (_, i) => anExecution({ id: `exec-${i}` })),
  );

  renderApp('/executions');

  expect(await screen.findByText('50+ executions \u00b7 all history')).toBeDefined();
});

test('shouldSayNoRunsMatchWhenASubmittedFilterFindsNothing', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'nightly{Enter}');

  expect(await screen.findByText(NO_MATCHES)).toBeDefined();
});

test('shouldShowNoMatchesWithoutAskingTheApiWhenAStateIsUnknown', async () => {
  const { user, field, api } = await renderGreetGreenAndSync();

  await user.type(field, 'state:fail{Enter}');

  expect(await screen.findByText(NO_MATCHES)).toBeDefined();
  expect(listRequestsParams(api.requests).filter((params) => params.state)).toEqual([]);
});

test('shouldListTheExecutionsTheApiReturnsInTheOrderReturned', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => [
    anExecution({ id: 'exec-newest', createdAt: '2026-12-08T12:02:00Z' }),
    anExecution({ id: 'exec-middle', createdAt: '2026-12-08T12:01:00Z' }),
    anExecution({ id: 'exec-oldest', createdAt: '2026-12-08T12:00:00Z' }),
  ]);

  renderApp('/executions');

  await waitFor(() =>
    expect(listedExecutionIds()).toEqual(['exec-newest', 'exec-middle', 'exec-oldest']),
  );
});

test('shouldKeepTheRowsWhileTypingAndApplyTheFilterOnEnter', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'sync');
  expect(listedExecutionIds()).toEqual(EVERY_EXECUTION);

  await user.keyboard('{Enter}');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-sync']));
});

test('shouldSubmitWithoutTakingASuggestionWhenEnterIsPressedWhileSuggestionsAreShown', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'workflow:gre');
  expect(screen.queryAllByRole('option').map((option) => option.textContent)).toEqual([
    'green',
    'greet',
  ]);
  await user.keyboard('{Enter}');

  expect(field).toHaveProperty('value', 'workflow:gre');
  expect(screen.queryByRole('listbox')).toBeNull();
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-greet', 'exec-green']));
});

test('shouldSubmitWithoutTakingTheSuggestionUnderThePointerWhenEnterIsPressed', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'workflow:gre');
  await user.hover(screen.getByRole('option', { name: 'greet' }));
  await user.keyboard('{Enter}');

  expect(field).toHaveProperty('value', 'workflow:gre');
});

test.each([
  ['Click', (user: UserEvent) => user.click(screen.getByRole('option', { name: 'green' }))],
  ['Tab', (user: UserEvent) => user.keyboard('{Tab}')],
  ['TheDownArrowThenEnter', (user: UserEvent) => user.keyboard('{ArrowDown}{Enter}')],
])('shouldTakeASuggestionWithoutApplyingItWhenPickedWith%s', async (_, pick) => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'workflow:gre');
  await pick(user);

  expect(field).toHaveProperty('value', 'workflow:green ');
  expect(listedExecutionIds()).toEqual(EVERY_EXECUTION);
});

test.each([
  [
    'TheClearButton',
    (user: UserEvent) => user.click(screen.getByRole('button', { name: 'Clear filter' })),
  ],
  ['Escape', (user: UserEvent) => user.keyboard('{Escape}')],
])('shouldShowEveryExecutionAgainWhenTheFilterIsClearedWith%s', async (_, clear) => {
  const { user, field } = await renderGreetGreenAndSync();
  await user.type(field, 'sync{Enter}');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-sync']));

  await clear(user);

  expect(field).toHaveProperty('value', '');
  await waitFor(() => expect(listedExecutionIds()).toEqual(EVERY_EXECUTION));
});

test('shouldOpenTheSuggestionsOnTheDownArrowRatherThanOnFocus', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.click(field);
  expect(screen.queryByRole('listbox')).toBeNull();

  await user.keyboard('{ArrowDown}');
  expect(screen.queryByRole('listbox')).not.toBeNull();
});

test('shouldApplyAStatusButtonAtOnceKeepingTheRestOfTheField', async () => {
  const { user, field } = await renderGreetGreenAndSync();

  await user.type(field, 'workflow:gre');
  await user.click(screen.getByRole('button', { name: 'Failed' }));

  expect(field).toHaveProperty('value', 'workflow:gre state:FAILED');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-greet']));
});

test('shouldCountTheFailedExecutionsOnScreenInTheTabTitle', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => [
    anExecution({ id: 'exec-4', state: 'FAILED' }),
    anExecution({ id: 'exec-3', state: 'KILLED' }),
    anExecution({ id: 'exec-2', state: 'SUCCESS' }),
    anExecution({ id: 'exec-1', state: 'FAILED' }),
  ]);

  renderApp('/executions');

  await waitFor(() => expect(document.title).toBe('Executions (2 failed) \u00b7 wf'));
});

test('shouldUpdateTheTabTitleWhenARefreshChangesTheFailedCount', async () => {
  vi.useFakeTimers();
  const api = fakeApi();
  api.get('/api/v1/executions', () => [anExecution({ id: 'exec-1', state: 'FAILED' })]);
  renderApp('/executions');
  await waitFor(() => expect(document.title).toBe('Executions (1 failed) \u00b7 wf'));

  api.get('/api/v1/executions', () => [anExecution({ id: 'exec-1', state: 'SUCCESS' })]);
  await vi.advanceTimersByTimeAsync(5_000);

  await waitFor(() => expect(document.title).toBe('Executions \u00b7 wf'));
});

test('shouldNameTheTaskThatCausedAFailureAndItsAttemptOutOfTheMaximumUnderItsStatus', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions', () => [
    anExecution({
      id: 'exec-failed',
      state: 'FAILED',
      failureCause: { taskId: 'fetch_billing', attempt: 3, maxAttempts: 3 },
    }),
    anExecution({ id: 'exec-killed', state: 'KILLED' }),
  ]);

  renderApp('/executions');

  const failed = await screen.findByRole('link', { name: /failed, fetch_billing attempt 3 of 3,/ });
  expect(failed.textContent).toContain('fetch_billing 3/3');
  const killed = screen.getByRole('link', { name: /killed/ });
  expect(killed.textContent).not.toMatch(/\d+\/\d+/);
});

test('shouldAdvanceAFinishedExecutionsStartTimeWithNoNewDataFromTheApi', async () => {
  vi.useFakeTimers({ now: new Date('2026-12-08T12:12:30Z') });
  const api = fakeApi();
  api.get('/api/v1/executions', () => [
    anExecution({
      state: 'SUCCESS',
      startedAt: '2026-12-08T12:00:00Z',
      endedAt: '2026-12-08T12:00:05Z',
    }),
  ]);
  renderApp('/executions');
  const row = await screen.findByRole('link', { name: 'greet, success, started 12m ago' });
  expect(within(row).queryByText('12m ago')).not.toBeNull();

  await act(() => vi.advanceTimersByTimeAsync(60_000));

  expect(row.getAttribute('aria-label')).toBe('greet, success, started 13m ago');
  expect(within(row).queryByText('13m ago')).not.toBeNull();
});

async function renderGreetGreenAndSync() {
  const api = fakeApi();
  api.get('/api/v1/executions', ({ url }) => {
    const states = url.searchParams.getAll('state');
    const fragment = url.searchParams.get('workflow') ?? url.searchParams.get('search') ?? '';
    return GREET_GREEN_AND_SYNC.filter(
      (e) => (states.length === 0 || states.includes(e.state)) && e.workflowKey.includes(fragment),
    );
  });
  const view = renderApp('/executions');
  await waitFor(() => expect(listedExecutionIds()).toEqual(EVERY_EXECUTION));
  return { ...view, api, field: screen.getByRole('combobox', { name: 'Filter executions' }) };
}
