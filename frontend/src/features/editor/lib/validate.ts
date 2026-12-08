import type { DraftSnapshot, DraftTask } from '../types';
import { pluginSchema } from './catalog';
import { dependenciesOf } from './dependencies';
import { branchesFor } from './flowables';

export interface Issue {
  level: 'error' | 'warn';
  message: string;
  taskId?: string;
  field?: string;
}

const TASK_ID_RE = /^[a-z][a-z0-9_]{0,63}$/;
const TASK_ID_RULE =
  'must start with a lowercase letter and use only lowercase letters, digits and _, 64 characters at most';
const NAMESPACE_KEY_RE = /^[a-z0-9][a-z0-9_.-]{0,63}$/;
const NAMESPACE_KEY_RULE =
  'must start with a lowercase letter or a digit and use only lowercase letters, digits, _, . and -, 64 characters at most';

function isBlank(v: unknown): boolean {
  if (v === undefined || v === null) return true;
  if (typeof v === 'string') return v.trim() === '';
  if (Array.isArray(v)) return v.length === 0;
  if (typeof v === 'object') return Object.keys(v as object).length === 0;
  return false;
}

export function missingRequired(task: DraftTask): string[] {
  const schema = pluginSchema(task.type);
  if (!schema) return [];
  const missing: string[] = [];
  for (const p of schema.properties) {
    if (!p.required) continue;
    if (p.type === 'task[]') {
      if ((task.children[p.name]?.length ?? 0) === 0) missing.push(p.name);
    } else if (isBlank(task.config[p.name])) {
      missing.push(p.name);
    }
  }
  return missing;
}

function findCycle(tasks: readonly DraftTask[]): string[] | null {
  const ids = new Set(tasks.map((t) => t.id));
  const dependencies = new Map(
    tasks.map((t) => [t.id, dependenciesOf(t, tasks).filter((d) => d !== t.id && ids.has(d))]),
  );
  const state = new Map<string, 'visiting' | 'done'>();
  const path: string[] = [];
  const visit = (id: string): string[] | null => {
    if (state.get(id) === 'done') return null;
    if (state.get(id) === 'visiting') return [...path.slice(path.indexOf(id)), id];
    state.set(id, 'visiting');
    path.push(id);
    for (const dep of dependencies.get(id) ?? []) {
      const cycle = visit(dep);
      if (cycle) return cycle;
    }
    path.pop();
    state.set(id, 'done');
    return null;
  };
  for (const t of tasks) {
    const cycle = visit(t.id);
    if (cycle) return cycle.reverse();
  }
  return null;
}

export function validate(draft: DraftSnapshot): Issue[] {
  const issues: Issue[] = [];
  if (isBlank(draft.namespace)) {
    issues.push({
      level: 'error',
      message: 'Add a namespace.',
      field: 'namespace',
    });
  } else if (!NAMESPACE_KEY_RE.test(draft.namespace)) {
    issues.push({
      level: 'error',
      field: 'namespace',
      message: `Namespace "${draft.namespace}" ${NAMESPACE_KEY_RULE}.`,
    });
  }
  if (isBlank(draft.key)) {
    issues.push({
      level: 'error',
      message: 'Add a key.',
      field: 'key',
    });
  } else if (!NAMESPACE_KEY_RE.test(draft.key)) {
    issues.push({
      level: 'error',
      field: 'key',
      message: `Key "${draft.key}" ${NAMESPACE_KEY_RULE}.`,
    });
  }
  if (draft.tasks.length === 0) {
    issues.push({
      level: 'error',
      message: 'Add at least one task to run.',
    });
    return issues;
  }
  const ids = draft.tasks.map((t) => t.id);
  const seen = new Set<string>();
  const dupes = new Set<string>();
  for (const id of ids) {
    if (seen.has(id)) dupes.add(id);
    seen.add(id);
  }
  for (const t of draft.tasks) {
    if (isBlank(t.id)) {
      issues.push({
        level: 'error',
        taskId: t.id,
        field: 'id',
        message: 'Give this task an id.',
      });
    } else if (!TASK_ID_RE.test(t.id)) {
      issues.push({
        level: 'error',
        taskId: t.id,
        field: 'id',
        message: `Task id "${t.id}" ${TASK_ID_RULE}.`,
      });
    }
    if (dupes.has(t.id)) {
      issues.push({
        level: 'error',
        taskId: t.id,
        field: 'id',
        message: `Task id "${t.id}" is used more than once.`,
      });
    }
    for (const dep of t.dependsOn ?? []) {
      if (dep === t.id) {
        issues.push({
          level: 'error',
          taskId: t.id,
          message: `Task "${t.id}" depends on itself.`,
        });
      } else if (!seen.has(dep)) {
        issues.push({
          level: 'error',
          taskId: t.id,
          message: `Task "${t.id}" depends on "${dep}", which doesn't exist.`,
        });
      }
    }
    for (const name of missingRequired(t)) {
      const branch = branchesFor(t.type).includes(name);
      issues.push({
        level: 'error',
        taskId: t.id,
        field: name,
        message: branch
          ? `"${t.id}" needs at least one task in its ${name} branch.`
          : `"${t.id}" is missing required config: ${name}.`,
      });
    }
    for (const [branch, kids] of Object.entries(t.children)) {
      const childIds = new Set<string>();
      for (const child of kids) {
        const label = child.id || 'a task';
        if (isBlank(child.id)) {
          issues.push({
            level: 'error',
            taskId: t.id,
            message: `A task in "${t.id}" -> ${branch} needs an id.`,
          });
        } else if (!TASK_ID_RE.test(child.id)) {
          issues.push({
            level: 'error',
            taskId: t.id,
            message: `Task id "${child.id}" in "${t.id}" -> ${branch} ${TASK_ID_RULE}.`,
          });
        } else if (childIds.has(child.id)) {
          issues.push({
            level: 'error',
            taskId: t.id,
            message: `Duplicate task id "${child.id}" inside "${t.id}" -> ${branch}.`,
          });
        }
        childIds.add(child.id);
        for (const name of missingRequired(child)) {
          issues.push({
            level: 'error',
            taskId: t.id,
            message: `"${label}" in ${branch} is missing required config: ${name}.`,
          });
        }
      }
    }
  }
  const cycle = findCycle(draft.tasks);
  if (cycle) {
    issues.push({
      level: 'error',
      message: `Tasks ${cycle.join(' -> ')} form a cycle. A Task with no dependsOn waits for the Task declared before it.`,
    });
  }
  return issues;
}

export function invalidTaskIds(issues: Issue[]): Set<string> {
  const out = new Set<string>();
  for (const i of issues) if (i.level === 'error' && i.taskId) out.add(i.taskId);
  return out;
}
