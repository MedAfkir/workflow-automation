import type { RefObject } from 'react';

import { FilterInput } from '@/shared/filter/FilterInput';
import { type FilterSchema, setSingleValue, valuesForKey } from '@/shared/filter/filterQuery';
import type { Freshness } from '@/shared/hooks/useRefreshingQuery';
import { ChipGroup, type ChipOption } from '@/shared/ui/ChipGroup';
import { Toolbar, ToolbarDivider } from '@/shared/ui/Toolbar';

import type { ExecutionState, ExecutionSummary } from '../types';
import { FreshnessIndicator } from './FreshnessIndicator';

type StateChip = 'ALL' | ExecutionState;

const STATE_CHIPS: ChipOption<StateChip>[] = [
  { value: 'ALL', label: 'All' },
  { value: 'RUNNING', label: 'Running' },
  { value: 'SUCCESS', label: 'Success' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'KILLED', label: 'Killed' },
];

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
  const states = valuesForKey(query, 'state');
  const isActive = (value: StateChip) =>
    value === 'ALL'
      ? states.length === 0
      : states.length === 1 && states[0].toUpperCase() === value;
  const selectState = (value: StateChip) =>
    onQuerySubmit(setSingleValue(query, 'state', value === 'ALL' ? null : value));

  return (
    <Toolbar>
      <ChipGroup options={STATE_CHIPS} isActive={isActive} onSelect={selectState} />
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
      <div className="ml-auto flex items-center gap-3">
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
