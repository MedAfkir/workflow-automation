import { screen } from '@testing-library/react';

import type { WorkflowSummaryWire } from './api';

const WORKFLOW_PAGE = /^\/workflows\/([^/]+)$/;

export function aWorkflow(overrides: Partial<WorkflowSummaryWire> = {}): WorkflowSummaryWire {
  return {
    id: 'wf-greet',
    namespace: 'demo',
    key: 'greet',
    enabled: true,
    currentRevision: 1,
    triggerCount: 0,
    updatedAt: '2026-12-08T12:00:00Z',
    ...overrides,
  };
}

export function listedWorkflowIds(): string[] {
  return screen.queryAllByRole('link').flatMap((link) => {
    const id = WORKFLOW_PAGE.exec(link.getAttribute('href') ?? '')?.[1];
    return id && id !== 'new' ? [id] : [];
  });
}
