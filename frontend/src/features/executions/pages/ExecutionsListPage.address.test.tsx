import { screen, waitFor } from '@testing-library/react';
import { expect, test } from 'vitest';

import { anExecution, listedExecutionIds, listRequestsParams } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const GREET_GREEN_AND_SYNC = [
  anExecution({ id: 'exec-greet', workflowKey: 'greet', state: 'FAILED' }),
  anExecution({ id: 'exec-green', workflowKey: 'green', state: 'SUCCESS' }),
  anExecution({ id: 'exec-sync', workflowKey: 'sync', state: 'FAILED' }),
];

test('shouldWriteTheSubmittedFilterIntoTheAddressAsOneHistoryStep', async () => {
  const { user, field } = await openTheList('/executions');
  const steps = history.length;

  await user.type(field, 'sync state:FAILED workflow:greet state:KILLED');
  expect(address()).toBe('/executions');
  expect(history.length).toBe(steps);

  await user.keyboard('{Enter}');
  expect(address()).toBe('/executions?state=FAILED,KILLED&workflow=greet&search=sync');
  expect(history.length).toBe(steps + 1);
});

test('shouldWriteTheAddressWhenAStatusButtonIsClicked', async () => {
  const { user } = await openTheList('/executions');
  const steps = history.length;

  await user.click(screen.getByRole('button', { name: 'Problems' }));

  expect(address()).toBe('/executions?state=FAILED,KILLED');
  expect(history.length).toBe(steps + 1);
});

test('shouldAddNoHistoryStepWhenTheSubmittedFilterIsAlreadyInTheAddress', async () => {
  const { user, field } = await openTheList('/executions');
  await user.type(field, 'sync{Enter}');
  const steps = history.length;

  await user.type(field, ' {Enter}');

  expect(address()).toBe('/executions?search=sync');
  expect(history.length).toBe(steps);
});

test('shouldRestoreTheFieldAndTheListFromTheAddress', async () => {
  const { field, api } = await openTheList(
    '/executions?state=FAILED,KILLED&workflow=greet&search=sync',
  );

  expect(field).toHaveProperty('value', 'state:FAILED state:KILLED workflow:greet sync');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-greet']));
  expect(listRequestsParams(api.requests)).toEqual([
    { state: ['FAILED', 'KILLED'], workflow: ['greet'], search: ['sync'], limit: ['50'] },
  ]);
});

test('shouldRestoreThePreviousSubmittedFilterOnBack', async () => {
  const { user, field } = await openTheList('/executions');
  await user.type(field, 'sync{Enter}');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-sync']));
  await user.clear(field);
  await user.type(field, 'workflow:greet{Enter}');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-greet']));

  history.back();

  await waitFor(() => expect(address()).toBe('/executions?search=sync'));
  expect(field).toHaveProperty('value', 'sync');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-sync']));
});

async function openTheList(path: string) {
  const api = fakeApi();
  api.get('/api/v1/executions', ({ url }) => {
    const states = url.searchParams.getAll('state');
    const fragment = url.searchParams.get('workflow') ?? url.searchParams.get('search') ?? '';
    return GREET_GREEN_AND_SYNC.filter(
      (e) => (states.length === 0 || states.includes(e.state)) && e.workflowKey.includes(fragment),
    );
  });
  const view = renderApp(path);
  const field = await screen.findByRole('combobox', { name: 'Filter executions' });
  await waitFor(() => expect(listedExecutionIds()).not.toEqual([]));
  return { ...view, api, field };
}

function address() {
  return location.pathname + location.search;
}
