import type { RefObject } from 'react';

import { parseListFilter } from '@/features/executions/lib/listFilter';
import { EXECUTION_STATES, isExecutionLive } from '@/features/executions/lib/state';
import { FilterInput } from '@/shared/filter/FilterInput';
import { type FilterSchema, setValues } from '@/shared/filter/filterQuery';
import type { Freshness } from '@/shared/hooks/useRefreshingQuery';
import { ChipGroup, type ChipOption } from '@/shared/ui/ChipGroup';
import { Toolbar, ToolbarDivider } from '@/shared/ui/Toolbar';

import type { ExecutionState, ExecutionSummary } from '../types';
import { FreshnessIndicator } from './FreshnessIndicator';

type StatusButton = 'ALL' | 'LIVE' | 'PROBLEMS' | 'SUCCESS';

const STATUS_BUTTONS: ChipOption<StatusButton>[] = [
  { value: 'ALL', label: 'All' },
  { value: 'LIVE', label: 'Live' },
  { value: 'PROBLEMS', label: 'Problems' },
  { value: 'SUCCESS', label: 'Success' },
];

const STATES_OF: Record<StatusButton, readonly ExecutionState[]> = {
  ALL: [],
  LIVE: EXECUTION_STATES.filter(isExecutionLive),
  PROBLEMS: ['FAILED', 'KILLED'],
  SUCCESS: ['SUCCESS'],
};

interface ExecutionFiltersProps {
  query: string;
  onQueryChange: (value: string) => void;
  onQuerySubmit: (value: string) => void;
  schema: FilterSchema<ExecutionSummary>;
  items: ExecutionSummary[];
  resultCount: number | undefined;
  resultLimit: number;
  freshness: Freshness | undefined;
  searchInputRef: RefObject<HTMLInputElement>;
}

export function ExecutionFilters({
  query,
  onQueryChange,
  onQuerySubmit,
  schema,
  items,
  resultCount,
  resultLimit,
  freshness,
  searchInputRef,
}: ExecutionFiltersProps) {
  const fieldStates = new Set(parseListFilter(query).state?.map((state) => state.toUpperCase()));
  const isLit = (button: StatusButton) =>
    STATES_OF[button].length === fieldStates.size &&
    STATES_OF[button].every((state) => fieldStates.has(state));
  const selectStatus = (button: StatusButton) =>
    onQuerySubmit(setValues(query, 'state', STATES_OF[button]));

  return (
    <Toolbar>
      <ChipGroup options={STATUS_BUTTONS} isActive={isLit} onSelect={selectStatus} />
      <ToolbarDivider />
      <FilterInput
        className="w-96"
        value={query}
        onChange={onQueryChange}
        onSubmit={onQuerySubmit}
        schema={schema}
        items={items}
        inputRef={searchInputRef}
        ariaLabel="Filter executions"
        placeholder="Filter - try state:running or workflow:greet"
      />
      <div className="ml-auto flex flex-wrap items-center justify-end gap-x-3 gap-y-1">
        {resultCount !== undefined && <HistoryCount count={resultCount} limit={resultLimit} />}
        {freshness && <FreshnessIndicator freshness={freshness} />}
      </div>
    </Toolbar>
  );
}

function HistoryCount({ count, limit }: { count: number; limit: number }) {
  const shown = count >= limit ? `${limit}+` : String(count);
  const noun = count === 1 ? 'execution' : 'executions';
  return (
    <span className="whitespace-nowrap font-mono text-xs tabular-nums text-cmd-fg-mute">
      {`${shown} ${noun} \u00b7 all history`}
    </span>
  );
}
