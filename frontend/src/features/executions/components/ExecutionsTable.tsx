import { Terminal } from 'lucide-react';

import { useRovingFocus } from '@/shared/hooks/useRovingFocus';
import { cn } from '@/shared/lib/cn';
import { CommandHint, EmptyState, NoMatches } from '@/shared/ui/States';
import { TableHeader } from '@/shared/ui/Table';

import { type OpenedRow, useBackToTheOpenedRow } from '../hooks/useBackToTheOpenedRow';
import { useRowsHeldUnderPointer } from '../hooks/useRowsHeldUnderPointer';
import type { ExecutionSummary } from '../types';
import { ExecutionRow } from './ExecutionRow';
import { EXECUTION_COLUMNS, ROW_GRID } from './grid';
import { NewExecutionsPill } from './NewExecutionsPill';

interface ExecutionsTableProps {
  executions: ExecutionSummary[];
  resultLimit: number;
  isFiltered: boolean;
  onClearFilters: () => void;
  openedRow?: OpenedRow;
  onRowOpen: (row: OpenedRow) => void;
}

export function ExecutionsTable({
  executions,
  resultLimit,
  isFiltered,
  onClearFilters,
  openedRow,
  onRowOpen,
}: ExecutionsTableProps) {
  const held = useRowsHeldUnderPointer(executions);
  const roving = useRovingFocus<HTMLAnchorElement>(held.rows.map((e) => e.id));
  const back = useBackToTheOpenedRow(openedRow, roving.elementOf);

  if (held.rows.length === 0) {
    return isFiltered ? (
      <NoMatches message="No runs match these filters" onClear={onClearFilters} />
    ) : (
      <EmptyState
        icon={Terminal}
        title="No executions yet"
        description="Runs appear here the moment a workflow fires. Trigger one from the CLI:"
      >
        <CommandHint>wf run &lt;namespace&gt;/&lt;workflow&gt;</CommandHint>
      </EmptyState>
    );
  }

  return (
    <div
      ref={back.listRef}
      className="flex-1 overflow-auto bg-cmd-surface"
      onKeyDown={roving.onKeyDown}
      onPointerEnter={held.hold}
      onPointerLeave={held.release}
      aria-label="Executions"
    >
      <TableHeader
        grid={ROW_GRID}
        columns={EXECUTION_COLUMNS}
        afterLabel={{ Workflow: <NewExecutionsPill count={held.newCount} limit={resultLimit} /> }}
      />
      <div>
        {held.rows.map((e) => {
          const left = held.leftTheList(e.id);
          return (
            <div
              key={e.id}
              role={left ? 'group' : undefined}
              aria-label={left ? 'No longer in this list' : undefined}
              className={cn('motion-safe:transition-[filter]', left && 'grayscale')}
              onClickCapture={() => onRowOpen(back.positionOf(e.id))}
            >
              <ExecutionRow
                execution={e}
                active={e.id === roving.activeId}
                {...roving.itemProps(e.id)}
              />
            </div>
          );
        })}
      </div>
    </div>
  );
}
