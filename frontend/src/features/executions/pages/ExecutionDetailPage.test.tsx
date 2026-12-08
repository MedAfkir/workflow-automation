import { waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';

import { anExecutionDetail } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

test('shouldNameTheWorkflowAndStateInTheTabTitle', async () => {
  const api = fakeApi();
  api.get('/api/v1/executions/exec-1', () =>
    anExecutionDetail({ id: 'exec-1', workflowKey: 'nightly-billing', state: 'FAILED' }),
  );

  renderApp('/executions/exec-1');

  await waitFor(() => expect(document.title).toBe('nightly-billing \u00b7 FAILED \u00b7 wf'));
});

test('shouldUpdateTheTabTitleWhenTheStateChanges', async () => {
  vi.useFakeTimers();
  const api = fakeApi();
  api.get('/api/v1/executions/exec-1', () =>
    anExecutionDetail({ id: 'exec-1', workflowKey: 'greet', state: 'RUNNING' }),
  );
  renderApp('/executions/exec-1');
  await waitFor(() => expect(document.title).toBe('greet \u00b7 RUNNING \u00b7 wf'));

  api.get('/api/v1/executions/exec-1', () =>
    anExecutionDetail({ id: 'exec-1', workflowKey: 'greet', state: 'SUCCESS' }),
  );
  await vi.advanceTimersByTimeAsync(2_000);

  await waitFor(() => expect(document.title).toBe('greet \u00b7 SUCCESS \u00b7 wf'));
});
