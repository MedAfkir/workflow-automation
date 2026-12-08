import { waitFor } from '@testing-library/react';
import { expect, test } from 'vitest';

import { anExecution, listedExecutionIds } from '@/features/executions/testing';
import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';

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
