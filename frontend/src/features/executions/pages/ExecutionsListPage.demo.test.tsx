import { screen, waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';

import { listedExecutionIds } from '@/features/executions/testing';
import { mockExecution, mockExecutions } from '@/mocks/executions';
import { hidePage, showPage } from '@/test/pageVisibility';
import { renderApp } from '@/test/renderApp';
import { backendStatus } from '@/test/sidebar';

vi.hoisted(() => vi.stubEnv('VITE_DEMO', 'true'));

test.each([
  ['States', 'state:FAILED state:killed', ['exec-003', 'exec-005', 'exec-010']],
  ['Workflow', 'workflow:SYNC', ['exec-002', 'exec-006']],
  ['Namespace', 'namespace:integ', ['exec-004']],
  ['Trigger', 'trigger:schedule', ['exec-003', 'exec-006', 'exec-009']],
  ['Execution', 'execution:7F3A', [mockExecution.id]],
  ['FreeText', 'sales', ['exec-007']],
  ['TwoKeys', 'state:FAILED workflow:nightly', ['exec-003']],
])('shouldFilterTheMockExecutionsBy%s', async (_, filter, expected) => {
  const { user } = renderApp('/executions');
  // A file's first role query is slow: run it on the field, already on screen, so that it does
  // not use up the list's one-second wait.
  const field = await screen.findByRole('combobox', { name: 'Filter executions' });
  await waitFor(() => expect(listedExecutionIds()).toHaveLength(mockExecutions.length));

  await user.type(field, `${filter}{Enter}`);

  await waitFor(() => expect(listedExecutionIds()).toEqual(expected));
});

test('shouldListExecutionsNewestFirst', async () => {
  renderApp('/executions');

  await waitFor(() => expect(listedExecutionIds()).toHaveLength(mockExecutions.length));

  const createdAt = listedExecutionIds().map(
    (id) => mockExecutions.find((e) => e.id === id)?.createdAt,
  );
  expect(createdAt).toEqual([...createdAt].sort().reverse());
});

test('shouldSayDemoDataInTheSidebarAndUpToDateInTheList', async () => {
  renderApp('/executions');

  await waitFor(() => expect(listedExecutionIds()).toHaveLength(mockExecutions.length));

  expect(backendStatus()).toBe('demo data');
  expect(screen.getByRole('status').textContent).toBe('up to date');
});

test('shouldStayUpToDateWhenThePageIsShownAgain', async () => {
  renderApp('/executions');
  await waitFor(() => expect(listedExecutionIds()).toHaveLength(mockExecutions.length));

  hidePage();
  showPage();

  await waitFor(() => expect(screen.getByRole('status').textContent).toBe('up to date'));
});
