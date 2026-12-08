import type { Edge } from '@xyflow/react';

import { workflowEdges, type WorkflowTask } from '@/features/workflows';

import type { DraftTask, TaskStart } from '../types';

export function previousTaskId(tasks: readonly DraftTask[], id: string): string | undefined {
  const i = tasks.findIndex((t) => t.id === id);
  return i > 0 ? tasks[i - 1]?.id : undefined;
}

export function dependenciesOf(task: DraftTask, tasks: readonly DraftTask[]): string[] {
  if (task.dependsOn) return task.dependsOn;
  const previous = previousTaskId(tasks, task.id);
  return previous ? [previous] : [];
}

export function startOf(task: DraftTask): TaskStart {
  if (!task.dependsOn) return 'previous';
  return task.dependsOn.length > 0 ? 'chosen' : 'rightAway';
}

export function dependsOnFor(
  start: TaskStart,
  task: DraftTask,
  tasks: readonly DraftTask[],
): string[] | undefined {
  switch (start) {
    case 'previous':
      return undefined;
    case 'rightAway':
      return [];
    case 'chosen': {
      const current = dependenciesOf(task, tasks);
      return task.dependsOn ?? (current.length > 0 ? current : undefined);
    }
  }
}

export function resolveDependencies(tasks: readonly DraftTask[]): WorkflowTask[] {
  return tasks.map((t) => ({
    id: t.id,
    type: t.type,
    dependsOn: [...dependenciesOf(t, tasks)],
    explicitDependencies: t.dependsOn !== undefined,
  }));
}

export function draftEdges(tasks: readonly DraftTask[]): Edge[] {
  const ids = new Set(tasks.map((t) => t.id));
  return workflowEdges(resolveDependencies(tasks))
    .filter((e) => ids.has(e.source))
    .map((e) => (e.className === 'dashed' ? { ...e, selectable: false } : e));
}
