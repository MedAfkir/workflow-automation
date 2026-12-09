import { screen, waitFor } from '@testing-library/react';
import { expect, test } from 'vitest';

import { aWorkflow, listedWorkflowIds } from '@/features/workflows/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

test('shouldFilterAsYouType', async () => {
  const { user, field } = await renderGreetAndSync();

  await user.type(field, 'sync');

  expect(listedWorkflowIds()).toEqual(['wf-sync']);
});

test('shouldNotOpenTheSuggestionsWhenTheFieldIsFocused', async () => {
  const { user, field } = await renderGreetAndSync();

  await user.click(field);

  expect(screen.queryByRole('listbox')).toBeNull();
});

async function renderGreetAndSync() {
  const api = fakeApi();
  api.get('/api/v1/workflows', () => [
    aWorkflow({ id: 'wf-greet', key: 'greet' }),
    aWorkflow({ id: 'wf-sync', key: 'sync' }),
  ]);
  const view = renderApp('/workflows');
  // A file's first role query is slow: run it on the field, already on screen, so that it does
  // not use up the list's one-second wait.
  const field = await screen.findByRole('combobox', { name: 'Filter workflows' });
  await waitFor(() => expect(listedWorkflowIds()).toEqual(['wf-greet', 'wf-sync']));
  return { ...view, field };
}
