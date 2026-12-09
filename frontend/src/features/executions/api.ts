import { isExecutionState } from '@/features/executions/lib/state';
import { ApiError, apiGet, apiPost } from '@/shared/api/client';
import { DEMO_MODE } from '@/shared/lib/env';

import type {
  Execution,
  ExecutionState,
  ExecutionSummary,
  FailureCause,
  TaskRun,
  TriggerType,
} from './types';

export interface ExecutionSummaryWire {
  id: string;
  workflowId: string;
  workflowKey: string;
  workflowNamespace: string;
  workflowRevision: number;
  state: ExecutionState;
  triggerType: TriggerType;
  triggerId: string | null;
  errorMessage: string | null;
  startedAt: string | null;
  endedAt: string | null;
  createdAt: string;
  failureCause: FailureCause | null;
  resumesAt: string | null;
}

interface ExecutionResponseWire extends Omit<ExecutionSummaryWire, 'failureCause' | 'resumesAt'> {
  workflowRevisionId: string;
  inputs: Record<string, unknown>;
  outputs: Record<string, unknown> | null;
}

interface TaskRunWire {
  id: string;
  taskId: string;
  taskType: string;
  sequence: number;
  state: TaskRun['state'];
  attempt: number;
  maxAttempts: number;
  parentTaskRunId: string | null;
  iteration: number | null;
  dependsOn: string[];
  explicitDependencies: boolean;
  inputs: Record<string, unknown> | null;
  outputs: Record<string, unknown> | null;
  errorMessage: string | null;
  errorCode: string | null;
  startedAt: string | null;
  endedAt: string | null;
}

export interface ExecutionDetailWire {
  execution: ExecutionResponseWire;
  taskRuns: TaskRunWire[];
}

function adaptSummary(w: ExecutionSummaryWire): ExecutionSummary {
  return {
    id: w.id,
    workflowId: w.workflowId,
    workflowKey: w.workflowKey,
    workflowNamespace: w.workflowNamespace,
    workflowRevision: w.workflowRevision,
    state: w.state,
    triggerType: w.triggerType,
    triggerId: w.triggerId,
    errorMessage: w.errorMessage,
    startedAt: w.startedAt,
    endedAt: w.endedAt,
    createdAt: w.createdAt,
    failureCause: w.failureCause,
    resumesAt: w.resumesAt,
  };
}

function adaptTaskRun(w: TaskRunWire, executionId: string): TaskRun {
  return {
    id: w.id,
    executionId,
    taskId: w.taskId,
    taskType: w.taskType,
    parentTaskRunId: w.parentTaskRunId,
    iteration: w.iteration,
    sequence: w.sequence,
    state: w.state,
    attempt: w.attempt,
    maxAttempts: w.maxAttempts,
    inputs: w.inputs,
    outputs: w.outputs,
    errorMessage: w.errorMessage,
    errorCode: w.errorCode,
    startedAt: w.startedAt,
    endedAt: w.endedAt,
    createdAt: w.startedAt ?? new Date().toISOString(),
    dependsOn: w.dependsOn,
    explicitDependencies: w.explicitDependencies,
  };
}

function adaptDetail(d: ExecutionDetailWire): Execution {
  const e = d.execution;
  return {
    id: e.id,
    workflowId: e.workflowId,
    workflowKey: e.workflowKey,
    workflowNamespace: e.workflowNamespace,
    workflowRevision: e.workflowRevision,
    state: e.state,
    triggerType: e.triggerType,
    triggerId: e.triggerId,
    inputs: e.inputs,
    outputs: e.outputs,
    errorMessage: e.errorMessage,
    startedAt: e.startedAt,
    endedAt: e.endedAt,
    createdAt: e.createdAt,
    failureCause: null,
    resumesAt: null,
    waitUntil: null,
    taskRuns: d.taskRuns.map((t) => adaptTaskRun(t, e.id)),
  };
}

export interface ExecutionsFilter {
  state?: string[];
  workflow?: string;
  namespace?: string;
  trigger?: string;
  execution?: string;
  search?: string;
}

export interface ExecutionsQuery extends ExecutionsFilter {
  limit?: number;
}

const TEXT_PARAMS = ['workflow', 'namespace', 'trigger', 'execution', 'search'] as const;

function matchesLikeTheApi(q: ExecutionsFilter): (e: ExecutionSummary) => boolean {
  const states = (q.state ?? []).map((state) => state.toUpperCase());
  const contains = (value: string, fragment: string | undefined) =>
    !fragment || value.toLowerCase().includes(fragment.toLowerCase());
  return (e) =>
    (states.length === 0 || states.includes(e.state)) &&
    (!q.trigger || e.triggerType === q.trigger.toUpperCase()) &&
    contains(e.workflowKey, q.workflow) &&
    contains(e.workflowNamespace, q.namespace) &&
    contains(e.id, q.execution) &&
    (!q.search || [e.workflowKey, e.workflowNamespace, e.id].some((v) => contains(v, q.search)));
}

export async function fetchExecutions(
  q: ExecutionsQuery,
  signal?: AbortSignal,
): Promise<ExecutionSummary[]> {
  if (q.state?.some((state) => !isExecutionState(state))) return [];
  if (DEMO_MODE) {
    const { mockExecutions } = await import('@/mocks/executions');
    const matching = mockExecutions
      .filter(matchesLikeTheApi(q))
      .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
    return q.limit ? matching.slice(0, q.limit) : matching;
  }
  const params = new URLSearchParams();
  for (const state of q.state ?? []) params.append('state', state);
  for (const key of TEXT_PARAMS) {
    const value = q[key];
    if (value) params.set(key, value);
  }
  if (q.limit) params.set('limit', String(q.limit));
  const path = `/api/v1/executions${params.size > 0 ? `?${params}` : ''}`;
  const wire = await apiGet<ExecutionSummaryWire[]>(path, { signal });
  return (wire ?? []).map(adaptSummary);
}

export async function fetchExecution(id: string, signal?: AbortSignal): Promise<Execution> {
  if (DEMO_MODE) {
    const { mockExecutions } = await import('@/mocks/executions');
    const execution = mockExecutions.find((e) => e.id === id);
    if (!execution) throw new ApiError(404, 'NOT_FOUND', `Execution ${id} not found`);
    return execution;
  }
  const wire = await apiGet<ExecutionDetailWire>(`/api/v1/executions/${id}`, { signal });
  if (!wire) throw new Error(`Execution ${id} not found`);
  return adaptDetail(wire);
}

export async function killExecution(id: string): Promise<void> {
  await apiPost<unknown>(`/api/v1/executions/${id}/kill`, {});
}
