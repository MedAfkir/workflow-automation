import { waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';

import { listedExecutionIds } from '@/features/executions/testing';
import { mockExecutions } from '@/mocks/executions';
import { renderApp } from '@/test/renderApp';

vi.hoisted(() => vi.stubEnv('VITE_DEMO', 'true'));

test('shouldListExecutionsNewestFirst', async () => {
  renderApp('/executions');

  await waitFor(() => expect(listedExecutionIds()).toHaveLength(mockExecutions.length));

  const createdAt = listedExecutionIds().map(
    (id) => mockExecutions.find((e) => e.id === id)?.createdAt,
  );
  expect(createdAt).toEqual([...createdAt].sort().reverse());
});
