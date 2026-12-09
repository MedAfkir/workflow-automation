import { focusManager, type QueryKey, useQuery } from '@tanstack/react-query';
import { useEffect, useLayoutEffect, useState } from 'react';

import { recheckBackend, useBackendStatus } from '@/shared/api/backendStatus';

const REFRESH_MS = 5_000;
const ANSWER_TIMEOUT_MS = 5_000;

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
  const freshness = useFreshness(query.dataUpdatedAt, query.isFetching);
  return { ...query, freshness };
}

function useFreshness(dataUpdatedAt: number, isFetching: boolean): Freshness | undefined {
  const { reachable, checking } = useBackendStatus();
  const [reopenedOnCachedData] = useState(dataUpdatedAt > 0 && isFetching);

  useLayoutEffect(() => {
    if (reopenedOnCachedData) recheckBackend();
  }, [reopenedOnCachedData]);

  useEffect(
    () =>
      focusManager.subscribe((visible) => {
        if (visible) recheckBackend();
      }),
    [],
  );

  if (dataUpdatedAt === 0) return undefined;
  if (checking) return { status: 'updating' };
  return reachable ? { status: 'up-to-date' } : { status: 'stale', since: new Date(dataUpdatedAt) };
}

async function answerWithin<T>(
  ms: number,
  signal: AbortSignal,
  request: (signal: AbortSignal) => Promise<T>,
): Promise<T> {
  const controller = new AbortController();
  const forwardAbort = () => controller.abort(signal.reason);
  signal.addEventListener('abort', forwardAbort, { once: true });
  const timer = setTimeout(
    () => controller.abort(new DOMException(`No answer within ${ms / 1000}s`, 'TimeoutError')),
    ms,
  );
  try {
    return await request(controller.signal);
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort', forwardAbort);
  }
}
