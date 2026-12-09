import { act, screen, waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';

import type { ExecutionSummaryWire } from '@/features/executions/api';
import { anExecution, anExecutionDetail, listedExecutionIds } from '@/features/executions/testing';
import { TOOLTIP_DELAY_MS } from '@/shared/ui/Tooltip';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const LIST = '/api/v1/executions';
const EXECUTIONS = [
  anExecution({ id: 'exec-greet', workflowKey: 'greet', state: 'FAILED' }),
  anExecution({ id: 'exec-green', workflowKey: 'green', state: 'SUCCESS' }),
  anExecution({ id: 'exec-sync', workflowKey: 'sync', state: 'KILLED' }),
  anExecution({ id: 'exec-billing', workflowKey: 'billing', state: 'FAILED' }),
];

test('shouldKeepTheFilterAndSelectTheOpenedRowWhenGoingBackFromItsExecution', async () => {
  const { user } = await openTheList('/executions?state=FAILED,KILLED');

  await user.click(row('exec-sync'));
  await theExecutionPageOf('sync');
  history.back();

  await waitFor(() => expect(address()).toBe('/executions?state=FAILED,KILLED'));
  expect(filterField()).toHaveProperty('value', 'state:FAILED state:KILLED');
  expect(listedExecutionIds()).toEqual(['exec-greet', 'exec-sync', 'exec-billing']);
  await waitFor(() => expect(document.activeElement).toBe(row('exec-sync')));
  await user.keyboard('{ArrowDown}');
  expect(document.activeElement).toBe(row('exec-billing'));
});

test('shouldRestoreTheListsScrollPositionWhenGoingBackFromAnExecution', async () => {
  const { user } = await openTheList('/executions?state=FAILED,KILLED');
  theList().scrollTop = 640;

  await user.click(row('exec-billing'));
  await theExecutionPageOf('billing');
  history.back();

  await waitFor(() =>
    expect(listedExecutionIds()).toEqual(['exec-greet', 'exec-sync', 'exec-billing']),
  );
  expect(theList().scrollTop).toBe(640);
});

test('shouldSelectNoRowWhenTheListIsOpenedFromTheSidebar', async () => {
  const { user } = await openTheList('/executions');
  theList().scrollTop = 640;
  await user.click(row('exec-sync'));
  await theExecutionPageOf('sync');

  const sidebarLink = screen.getByRole('link', { name: 'Executions' });
  await user.click(sidebarLink);

  await waitFor(() => expect(listedExecutionIds()).toEqual(EXECUTIONS.map((e) => e.id)));
  expect(document.activeElement).toBe(sidebarLink);
  expect(theList().scrollTop).toBe(0);
});

test('shouldKeepTheOpenedRowSelectedWhenNewExecutionsArrivedWhileOnItsPage', async () => {
  vi.useFakeTimers({ toFake: ['Date'] });
  const { user, api } = await openTheList('/executions?state=FAILED,KILLED');
  await user.click(row('exec-sync'));
  await theExecutionPageOf('sync');
  answerTheList(api, [anExecution({ id: 'exec-new', state: 'FAILED' }), ...EXECUTIONS]);
  vi.setSystemTime(Date.now() + 60_000);

  history.back();

  await waitFor(() =>
    expect(listedExecutionIds()).toEqual(['exec-new', 'exec-greet', 'exec-sync', 'exec-billing']),
  );
  expect(document.activeElement).toBe(row('exec-sync'));
});

test('shouldOpenNoTooltipOnTheOpenedRowWhenGoingBackAfterClickingIt', async () => {
  const { user } = await openTheList('/executions?state=FAILED,KILLED');
  await user.click(row('exec-sync'));
  await theExecutionPageOf('sync');

  history.back();

  await waitFor(() => expect(document.activeElement).toBe(row('exec-sync')));
  await act(() => new Promise((resolve) => setTimeout(resolve, TOOLTIP_DELAY_MS + 100)));
  expect(screen.queryAllByRole('tooltip')).toEqual([]);
});

test('shouldOpenTheOpenedRowsTooltipsWhenGoingBackAfterOpeningItWithTheKeyboard', async () => {
  const { user } = await openTheList('/executions?state=FAILED,KILLED');
  await act(() => row('exec-sync').focus());
  await user.keyboard('{Enter}');
  await theExecutionPageOf('sync');

  await user.keyboard('{Alt>}{ArrowLeft}{/Alt}');
  history.back();

  await waitFor(() => expect(document.activeElement).toBe(row('exec-sync')));
  await waitFor(() => expect(screen.queryAllByRole('tooltip')).not.toEqual([]));
});

async function openTheList(path: string) {
  const api = fakeApi();
  answerTheList(api, EXECUTIONS);
  for (const execution of EXECUTIONS) {
    api.get(`${LIST}/${execution.id}`, () => anExecutionDetail(execution));
  }
  const view = renderApp(path);
  await screen.findByRole('combobox', { name: 'Filter executions' });
  await waitFor(() => expect(listedExecutionIds()).not.toEqual([]));
  return { ...view, api };
}

function answerTheList(api: ReturnType<typeof fakeApi>, executions: ExecutionSummaryWire[]) {
  api.get(LIST, ({ url }) => {
    const states = url.searchParams.getAll('state');
    return executions.filter((e) => states.length === 0 || states.includes(e.state));
  });
}

async function theExecutionPageOf(workflowKey: string) {
  await screen.findByRole('heading', { name: workflowKey });
}

function row(id: string) {
  const link = screen
    .getAllByRole('link')
    .find((candidate) => candidate.getAttribute('href') === `/executions/${id}`);
  if (!link) throw new Error(`no row for ${id}`);
  return link;
}

function theList() {
  return screen.getByLabelText('Executions', { selector: 'div' });
}

function filterField() {
  return screen.getByRole('combobox', { name: 'Filter executions' });
}

function address() {
  return location.pathname + location.search;
}
