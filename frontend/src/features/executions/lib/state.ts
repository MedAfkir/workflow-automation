import type { ExecutionState } from '@/features/executions/types';

export const EXECUTION_STATES: readonly ExecutionState[] = [
  'CREATED',
  'RUNNING',
  'SUCCESS',
  'FAILED',
  'KILLED',
];

export function isExecutionState(value: string): boolean {
  return EXECUTION_STATES.some((state) => state === value.toUpperCase());
}

/** Not terminal yet: still waiting for a dispatcher or running. */
export function isExecutionLive(state: ExecutionState): boolean {
  return state === 'CREATED' || state === 'RUNNING';
}
