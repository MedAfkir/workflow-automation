import { screen, waitFor } from '@testing-library/react';
import { expect, test } from 'vitest';

import { anExecution, listedExecutionIds, listRequestsParams } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const ONE_PER_STATE = [
  anExecution({ id: 'exec-created', state: 'CREATED', startedAt: null, endedAt: null }),
  anExecution({ id: 'exec-running', state: 'RUNNING', endedAt: null }),
  anExecution({ id: 'exec-success', state: 'SUCCESS' }),
  anExecution({ id: 'exec-failed', state: 'FAILED' }),
  anExecution({ id: 'exec-killed', state: 'KILLED' }),
];
const EVERY_EXECUTION = ONE_PER_STATE.map((e) => e.id);
const STATUS_BUTTONS = ['All', 'Live', 'Problems', 'Success'];

test.each([
  ['Live', 'state:CREATED state:RUNNING', ['CREATED', 'RUNNING'], ['exec-created', 'exec-running']],
  ['Problems', 'state:FAILED state:KILLED', ['FAILED', 'KILLED'], ['exec-failed', 'exec-killed']],
  ['Success', 'state:SUCCESS', ['SUCCESS'], ['exec-success']],
])(
  'shouldWriteAndSendTheStatesOf%sAtOnceWhenItsButtonIsClicked',
  async (button, written, sent, listed) => {
    const { user, field, api } = await renderOneExecutionPerState();

    await user.click(screen.getByRole('button', { name: button }));

    expect(field).toHaveProperty('value', written);
    await waitFor(() => expect(listedExecutionIds()).toEqual(listed));
    expect(listRequestsParams(api.requests).at(-1)?.state).toEqual(sent);
  },
);

test('shouldRemoveTheStateClausesAndListEveryExecutionWhenAllIsClicked', async () => {
  const { user, field } = await renderOneExecutionPerState();
  await user.type(field, 'state:FAILED{Enter}');
  await waitFor(() => expect(listedExecutionIds()).toEqual(['exec-failed']));

  await user.click(screen.getByRole('button', { name: 'All' }));

  expect(field).toHaveProperty('value', '');
  await waitFor(() => expect(listedExecutionIds()).toEqual(EVERY_EXECUTION));
});

test('shouldReplaceOnlyTheStateClausesKeepingATypedWorkflowKeyWhenProblemsIsClicked', async () => {
  const { user, field, api } = await renderOneExecutionPerState();

  await user.type(field, 'state:SUCCESS workflow:gre');
  await user.click(screen.getByRole('button', { name: 'Problems' }));

  expect(field).toHaveProperty('value', 'workflow:gre state:FAILED state:KILLED');
  await waitFor(() =>
    expect(listRequestsParams(api.requests).at(-1)).toEqual({
      state: ['FAILED', 'KILLED'],
      workflow: ['gre'],
      limit: ['50'],
    }),
  );
});

test.each([
  ['All', 'workflow:greet'],
  ['Problems', 'state:FAILED state:KILLED'],
  ['Problems', 'state:killed state:failed'],
  ['Problems', 'state:FAILED state:FAILED state:KILLED'],
  ['Live', 'state:RUNNING state:CREATED'],
  ['Success', 'state:success'],
  ['Nothing', 'state:RUNNING'],
  ['Nothing', 'state:FAILED'],
  ['Nothing', 'state:FAILED state:KILLED state:SUCCESS'],
  ['Nothing', 'state:fail'],
])('shouldLight%sWhenTheFieldHolds "%s"', async (lit, text) => {
  const { user, field } = await renderOneExecutionPerState();
  expect(litStatusButtons()).toBe('All');

  await user.type(field, text);

  expect(litStatusButtons()).toBe(lit);
});

async function renderOneExecutionPerState() {
  const api = fakeApi();
  api.get('/api/v1/executions', ({ url }) => {
    const states = url.searchParams.getAll('state');
    const fragment = url.searchParams.get('workflow') ?? '';
    return ONE_PER_STATE.filter(
      (e) => (states.length === 0 || states.includes(e.state)) && e.workflowKey.includes(fragment),
    );
  });
  const view = renderApp('/executions');
  // A file's first role query is slow: run it on the field, already on screen, so that it does
  // not use up the list's one-second wait.
  const field = await screen.findByRole('combobox', { name: 'Filter executions' });
  await waitFor(() => expect(listedExecutionIds()).toEqual(EVERY_EXECUTION));
  return { ...view, api, field };
}

function litStatusButtons(): string {
  const lit = STATUS_BUTTONS.filter(
    (name) => screen.getByRole('button', { name }).getAttribute('aria-pressed') === 'true',
  );
  return lit.length > 0 ? lit.join(' and ') : 'Nothing';
}
