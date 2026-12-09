import { act, screen, within } from '@testing-library/react';
import { beforeEach, expect, test, vi } from 'vitest';

import { anExecution, listedExecutionIds } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

const EXECUTIONS = '/api/v1/executions';
const REFRESH_MS = 5_000;

beforeEach(() => {
  vi.useFakeTimers({ now: new Date(2026, 11, 8, 12, 0, 0) });
});

test('shouldKeepTheRowsInPlaceAndAnnounceTheNewExecutionsWhileThePointerIsOverTheList', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => executions('exec-a', 'exec-b'));
  const { user } = await openTheList();
  await user.hover(theList());

  api.get(EXECUTIONS, () =>
    executions('exec-new-3', 'exec-new-2', 'exec-new-1', 'exec-a', 'exec-b'),
  );
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-a', 'exec-b']);
  expect(screen.getByText('3 new executions')).toBeTruthy();
});

test('shouldShowTheNewExecutionsAtTheTopAndDropThePillWhenThePointerLeavesTheList', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => executions('exec-a', 'exec-b'));
  const { user } = await openTheList();
  await user.hover(theList());
  api.get(EXECUTIONS, () =>
    executions('exec-new-3', 'exec-new-2', 'exec-new-1', 'exec-a', 'exec-b'),
  );
  await passTime(REFRESH_MS);
  expect(listedExecutionIds()).toEqual(['exec-a', 'exec-b']);

  await user.unhover(theList());

  expect(listedExecutionIds()).toEqual([
    'exec-new-3',
    'exec-new-2',
    'exec-new-1',
    'exec-a',
    'exec-b',
  ]);
  expect(screen.queryByText('3 new executions')).toBeNull();
});

test('shouldShowNewExecutionsAtOnceWhenThePointerIsElsewhere', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => executions('exec-a', 'exec-b'));
  const { user } = await openTheList();
  await user.hover(screen.getByRole('combobox', { name: 'Filter executions' }));

  api.get(EXECUTIONS, () => executions('exec-new', 'exec-a', 'exec-b'));
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-new', 'exec-a', 'exec-b']);
  expect(screen.queryByText('1 new execution')).toBeNull();
});

test('shouldUpdateTheRowsOnScreenInPlaceWhileThePointerIsOverTheList', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => [
    anExecution({ id: 'exec-a', state: 'RUNNING', endedAt: null }),
    anExecution({ id: 'exec-b' }),
  ]);
  const { user } = await openTheList();
  await user.hover(theList());

  api.get(EXECUTIONS, () => [
    anExecution({ id: 'exec-new' }),
    anExecution({ id: 'exec-a', state: 'FAILED' }),
    anExecution({ id: 'exec-b' }),
  ]);
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-a', 'exec-b']);
  expect(within(row('exec-a')).getByText('FAILED')).toBeTruthy();
});

test('shouldKeepARowThatLeftTheListInPlaceAndMarkItWhileThePointerIsOverTheList', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => executions('exec-a', 'exec-b', 'exec-c'));
  const { user } = await openTheList();
  await user.hover(theList());

  api.get(EXECUTIONS, () => executions('exec-new', 'exec-a', 'exec-c'));
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-a', 'exec-b', 'exec-c']);
  expect(screen.getByText('1 new execution')).toBeTruthy();
  const leftTheList = screen.getByRole('group', { name: 'No longer in this list' });
  expect(within(leftTheList).getByRole('link').getAttribute('href')).toBe('/executions/exec-b');

  await user.unhover(theList());

  expect(listedExecutionIds()).toEqual(['exec-new', 'exec-a', 'exec-c']);
  expect(screen.queryByRole('group', { name: 'No longer in this list' })).toBeNull();
});

test('shouldSay50PlusNewExecutionsWhenTheWholeAnswerIsNew', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, () => executions('exec-a'));
  const { user } = await openTheList();
  await user.hover(theList());

  api.get(EXECUTIONS, () =>
    executions(...Array.from({ length: 50 }, (_, i) => `exec-new-${String(50 - i)}`)),
  );
  await passTime(REFRESH_MS);

  expect(listedExecutionIds()).toEqual(['exec-a']);
  expect(screen.getByText('50+ new executions')).toBeTruthy();
});

test('shouldShowANewlySubmittedFiltersResultAtOnceWhileThePointerIsOverTheList', async () => {
  const api = fakeApi();
  api.get(EXECUTIONS, ({ url }) => {
    const search = url.searchParams.get('search');
    return [
      anExecution({ id: 'exec-greet', workflowKey: 'greet' }),
      anExecution({ id: 'exec-sync', workflowKey: 'sync' }),
    ].filter((e) => !search || e.workflowKey.includes(search));
  });
  const { user } = await openTheList();
  await user.keyboard('/sync{Enter}');
  await passTime(500);
  expect(listedExecutionIds()).toEqual(['exec-sync']);
  await user.hover(theList());

  await user.keyboard('{Backspace>4/}{Enter}');

  expect(listedExecutionIds()).toEqual(['exec-greet', 'exec-sync']);
  expect(screen.queryByText('1 new execution')).toBeNull();
});

function executions(...ids: string[]) {
  return ids.map((id) => anExecution({ id }));
}

async function openTheList() {
  const view = renderApp('/executions');
  await passTime(500);
  return view;
}

function passTime(ms: number) {
  return act(() => vi.advanceTimersByTimeAsync(ms));
}

function theList() {
  return screen.getByLabelText('Executions', { selector: 'div' });
}

function row(id: string) {
  const link = screen
    .getAllByRole('link')
    .find((candidate) => candidate.getAttribute('href') === `/executions/${id}`);
  if (!link) throw new Error(`no row for ${id}`);
  return link;
}
