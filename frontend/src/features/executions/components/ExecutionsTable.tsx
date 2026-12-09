import { Terminal } from 'lucide-react';

import { useMediaQuery } from '@/shared/hooks/useMediaQuery';
import { useRovingFocus } from '@/shared/hooks/useRovingFocus';
import { cn } from '@/shared/lib/cn';
import { PHONE_WINDOW } from '@/shared/lib/windowWidth';
import { CommandHint, EmptyState, NoMatches } from '@/shared/ui/States';
import { TableHeader, TableSkeleton } from '@/shared/ui/Table';

import { type OpenedRow, useBackToTheOpenedRow } from '../hooks/useBackToTheOpenedRow';
import { useRowsHeldUnderPointer } from '../hooks/useRowsHeldUnderPointer';
import type { ExecutionSummary } from '../types';
import { ExecutionRow, ExecutionRowSkeleton } from './ExecutionRow';
import { EXECUTION_COLUMNS, ROW_GRID, STACKED_COLUMNS, STACKED_GRID } from './grid';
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
  const stacked = useMediaQuery(PHONE_WINDOW);
  const held = useRowsHeldUnderPointer(executions);
  const roving = useRovingFocus<HTMLAnchorElement>(held.rows.map((e) => e.id));
  const back = useBackToTheOpenedRow(openedRow, roving.elementOf);
  const pill = <NewExecutionsPill count={held.newCount} limit={resultLimit} />;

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
      {stacked ? (
        <TableHeader grid={STACKED_GRID} columns={STACKED_COLUMNS} afterLabel={{ Status: pill }} />
      ) : (
        <TableHeader grid={ROW_GRID} columns={EXECUTION_COLUMNS} afterLabel={{ Workflow: pill }} />
      )}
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
                stacked={stacked}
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

export function ExecutionsTableSkeleton() {
  const stacked = useMediaQuery(PHONE_WINDOW);
  return (
    <TableSkeleton
      grid={stacked ? STACKED_GRID : ROW_GRID}
      columns={stacked ? STACKED_COLUMNS : EXECUTION_COLUMNS}
      rows={8}
    >
      <ExecutionRowSkeleton stacked={stacked} />
    </TableSkeleton>
  );
}
