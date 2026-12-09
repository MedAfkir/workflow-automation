import type { ExecutionsFilter } from '@/features/executions/api';
import { parseClauses } from '@/shared/filter/filterQuery';

const TEXT_KEYS = ['workflow', 'namespace', 'trigger', 'execution'] as const;
const KEYS = new Set<string>(['state', ...TEXT_KEYS]);

export function parseListFilter(query: string): ExecutionsFilter {
  const clauses = parseClauses(query, KEYS);
  const valuesOf = (key: string | null) =>
    clauses.filter((clause) => clause.key === key).map((clause) => clause.value);

  const filter: ExecutionsFilter = {};
  const states = valuesOf('state');
  if (states.length > 0) filter.state = states;
  for (const key of TEXT_KEYS) {
    const value = valuesOf(key).join(' ');
    if (value) filter[key] = value;
  }
  const search = valuesOf(null).join(' ');
  if (search) filter.search = search;
  return filter;
}
