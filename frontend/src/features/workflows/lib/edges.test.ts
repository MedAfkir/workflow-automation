import { afterEach, describe, expect, it, vi } from 'vitest';

import { fetchWorkflow } from '@/features/workflows/api';
import { workflowEdges } from '@/features/workflows/lib/edges';

const README_EXAMPLE = `namespace: demo
key: greet
inputs:
  name: { type: string, default: World }
tasks:
  - id: hello
    type: io.workflowplatform.builtin.Log
    config:
      message: "Hello {{ inputs.name }}!"

  - id: fetch
    type: io.workflowplatform.builtin.Http
    dependsOn: []
    config:
      url: "https://example.com/users"

  - id: each
    type: io.workflowplatform.builtin.ForEach
    dependsOn: [hello, fetch]
    config:
      values: ["alpha", "beta", "gamma"]
      tasks:
        - id: log_item
          type: io.workflowplatform.builtin.Log
          config:
            message: "item {{ index }} = {{ value }}"
`;

const ETL = `namespace: demo
key: etl
tasks:
  - id: extract
    type: io.workflowplatform.builtin.Log
  - id: transform
    type: io.workflowplatform.builtin.Log
  - id: load
    type: io.workflowplatform.builtin.Log
`;

function workflowDetail(key: string, sourceYaml: string, tasks: unknown[]) {
  return {
    id: '0f6d2c1e-8a4b-4c3d-9e5f-1a2b3c4d5e6f',
    namespace: 'demo',
    key,
    enabled: true,
    currentRevision: 1,
    sourceYaml,
    tasks,
    createdAt: '2026-12-01T10:00:00Z',
    updatedAt: '2026-12-01T10:00:00Z',
  };
}

function apiReturns(body: unknown) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => Response.json(body)),
  );
}

async function edgesDrawnFor(body: { id: string }) {
  apiReturns(body);
  const workflow = await fetchWorkflow(body.id);
  return workflowEdges(workflow.tasks).map((e) => ({
    from: e.source,
    to: e.target,
    dashed: e.className === 'dashed',
  }));
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('the Workflow page edges', () => {
  it('draws the README example with no edge into fetch and solid edges into each', async () => {
    const edges = await edgesDrawnFor(
      workflowDetail('greet', README_EXAMPLE, [
        {
          id: 'hello',
          type: 'io.workflowplatform.builtin.Log',
          dependsOn: [],
          explicitDependencies: false,
        },
        {
          id: 'fetch',
          type: 'io.workflowplatform.builtin.Http',
          dependsOn: [],
          explicitDependencies: true,
        },
        {
          id: 'each',
          type: 'io.workflowplatform.builtin.ForEach',
          dependsOn: ['hello', 'fetch'],
          explicitDependencies: true,
        },
      ]),
    );

    expect(edges).toEqual([
      { from: 'hello', to: 'each', dashed: false },
      { from: 'fetch', to: 'each', dashed: false },
    ]);
  });

  it('draws an Implicit dependency as a dashed edge from the Task declared before it', async () => {
    const edges = await edgesDrawnFor(
      workflowDetail('etl', ETL, [
        {
          id: 'extract',
          type: 'io.workflowplatform.builtin.Log',
          dependsOn: [],
          explicitDependencies: false,
        },
        {
          id: 'transform',
          type: 'io.workflowplatform.builtin.Log',
          dependsOn: ['extract'],
          explicitDependencies: false,
        },
        {
          id: 'load',
          type: 'io.workflowplatform.builtin.Log',
          dependsOn: ['transform'],
          explicitDependencies: false,
        },
      ]),
    );

    expect(edges).toEqual([
      { from: 'extract', to: 'transform', dashed: true },
      { from: 'transform', to: 'load', dashed: true },
    ]);
  });
});
