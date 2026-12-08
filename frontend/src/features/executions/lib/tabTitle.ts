import type { Execution, ExecutionSummary } from '@/features/executions/types';

export function listTabTitle(executionsOnScreen: ExecutionSummary[]): string {
  const failed = executionsOnScreen.filter((e) => e.state === 'FAILED').length;
  return failed > 0 ? `Executions (${failed} failed)` : 'Executions';
}

export function executionTabTitle(execution: Execution | undefined): string {
  return execution ? `${execution.workflowKey} \u00b7 ${execution.state}` : 'Execution';
}
