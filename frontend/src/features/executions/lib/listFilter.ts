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

/**
 * The address query that names a submitted filter: the list API's parameters, states joined by
 * commas, never `limit`. Empty for no filter, else it starts with `?`.
 */
export function addressSearch(filter: ExecutionsFilter): string {
  const params = new URLSearchParams();
  if (filter.state) params.set('state', filter.state.join(','));
  for (const key of [...TEXT_KEYS, 'search'] as const) {
    const value = filter[key];
    if (value) params.set(key, value);
  }
  const search = params.toString().replaceAll('%2C', ',');
  return search && `?${search}`;
}

/**
 * The field text that submits the filter an address query names, so that
 * `parseListFilter(fieldTextFromAddress(addressSearch(filter)))` equals `filter`. A repeated
 * `state` is read as the API reads it; parameters the field cannot write are ignored.
 */
export function fieldTextFromAddress(search: string): string {
  const params = new URLSearchParams(search);
  const words = (value: string | null) => value?.split(/\s+/).filter(Boolean) ?? [];
  const states = params.getAll('state').flatMap((value) => value.split(',').filter(Boolean));
  return [
    ...states.map((state) => `state:${state}`),
    ...TEXT_KEYS.flatMap((key) => words(params.get(key)).map((word) => `${key}:${word}`)),
    ...words(params.get('search')),
  ].join(' ');
}
