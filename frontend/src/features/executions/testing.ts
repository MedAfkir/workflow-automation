import { screen } from '@testing-library/react';

import type { ExecutionDetailWire, ExecutionSummaryWire } from './api';

const EXECUTION_PAGE = /^\/executions\/([^/]+)$/;

export function anExecution(overrides: Partial<ExecutionSummaryWire> = {}): ExecutionSummaryWire {
  return {
    id: 'exec-1',
    workflowId: 'wf-greet',
    workflowKey: 'greet',
    workflowNamespace: 'demo',
    workflowRevision: 1,
    state: 'SUCCESS',
    triggerType: 'MANUAL',
    triggerId: null,
    errorMessage: null,
    startedAt: '2026-12-08T12:00:00Z',
    endedAt: '2026-12-08T12:00:05Z',
    createdAt: '2026-12-08T12:00:00Z',
    failureCause: null,
    resumesAt: null,
    ...overrides,
  };
}

export function anExecutionDetail(
  overrides: Partial<ExecutionSummaryWire> = {},
): ExecutionDetailWire {
  return {
    execution: {
      ...anExecution(overrides),
      workflowRevisionId: 'rev-greet-1',
      inputs: {},
      outputs: null,
    },
    taskRuns: [],
  };
}

export function listedExecutionIds(): string[] {
  return screen.queryAllByRole('link').flatMap((link) => {
    const id = EXECUTION_PAGE.exec(link.getAttribute('href') ?? '')?.[1];
    return id ? [id] : [];
  });
}
