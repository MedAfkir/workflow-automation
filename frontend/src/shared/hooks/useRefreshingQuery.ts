import {
  focusManager,
  hashKey,
  isCancelledError,
  type QueryKey,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import { useEffect, useReducer } from 'react';

const REFRESH_MS = 5_000;
const ANSWER_TIMEOUT_MS = 5_000;
const STALE_AFTER_FAILURES = 2;

export type Freshness =
  { status: 'up-to-date' } | { status: 'updating' } | { status: 'stale'; since: Date };

export function useRefreshingQuery<T>(
  queryKey: QueryKey,
  request: (signal: AbortSignal) => Promise<T>,
) {
  const query = useQuery({
    queryKey,
    queryFn: ({ signal }) => answerWithin(ANSWER_TIMEOUT_MS, signal, request),
    refetchInterval: REFRESH_MS,
    refetchIntervalInBackground: false,
    refetchOnWindowFocus: 'always',
    retry: false,
    networkMode: 'always',
  });
  const freshness = useFreshness(queryKey, query.dataUpdatedAt, query.isFetching);
  return { ...query, freshness };
}

type Phase = Freshness['status'];
type RefreshEvent = 'answered' | 'failed' | 'shown';

interface RefreshState {
  phase: Phase;
  failures: number;
}

function nextState(state: RefreshState, event: RefreshEvent): RefreshState {
  switch (event) {
    case 'answered':
      return { phase: 'up-to-date', failures: 0 };
    case 'failed': {
      const failures = state.failures + 1;
      const stale = state.phase !== 'up-to-date' || failures >= STALE_AFTER_FAILURES;
      return { phase: stale ? 'stale' : 'up-to-date', failures };
    }
    case 'shown':
      return { ...state, phase: 'updating' };
  }
}

function opensOn(refreshingCachedData: boolean): RefreshState {
  return { phase: refreshingCachedData ? 'updating' : 'up-to-date', failures: 0 };
}

function useFreshness(
  queryKey: QueryKey,
  dataUpdatedAt: number,
  isFetching: boolean,
): Freshness | undefined {
  const [state, dispatch] = useReducer(nextState, dataUpdatedAt > 0 && isFetching, opensOn);
  const queryCache = useQueryClient().getQueryCache();
  const queryHash = hashKey(queryKey);

  useEffect(
    () =>
      queryCache.subscribe((event) => {
        if (event.type !== 'updated' || event.query.queryHash !== queryHash) return;
        if (event.action.type === 'success') dispatch('answered');
        if (event.action.type === 'error' && !isCancelledError(event.action.error)) {
          dispatch('failed');
        }
      }),
    [queryCache, queryHash],
  );

  useEffect(
    () =>
      focusManager.subscribe((visible) => {
        if (visible) dispatch('shown');
      }),
    [],
  );

  if (dataUpdatedAt === 0) return undefined;
  return state.phase === 'stale'
    ? { status: 'stale', since: new Date(dataUpdatedAt) }
    : { status: state.phase };
}

async function answerWithin<T>(
  ms: number,
  signal: AbortSignal,
  request: (signal: AbortSignal) => Promise<T>,
): Promise<T> {
  const controller = new AbortController();
  const forwardAbort = () => controller.abort(signal.reason);
  signal.addEventListener('abort', forwardAbort, { once: true });
  const timer = setTimeout(() => controller.abort(new Error(`No answer within ${ms / 1000}s`)), ms);
  try {
    return await request(controller.signal);
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort', forwardAbort);
  }
}
