import type { Edge } from '@xyflow/react';

import type { WorkflowTask } from '@/features/workflows/types';

export function workflowEdges(tasks: readonly WorkflowTask[]): Edge[] {
  return tasks.flatMap((t) =>
    t.dependsOn.map((dep) => ({
      id: `${dep}->${t.id}`,
      source: dep,
      target: t.id,
      className: t.explicitDependencies ? undefined : 'dashed',
    })),
  );
}
