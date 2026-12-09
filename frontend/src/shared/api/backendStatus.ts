import { create } from 'zustand';

import { DEMO_MODE } from '@/shared/lib/env';

const UNREACHABLE_AFTER_FAILURES = 2;

export type RequestOutcome = 'answered' | 'failed';

/**
 * What the app knows of the backend, from every request sent through `shared/api/client.ts`.
 * `reachable` is undefined until the first request ends. While `checking`, the next request
 * decides on its own; otherwise two failed requests in a row make the backend unreachable and
 * any answer makes it reachable again. In demo mode no request is sent and it stays reachable.
 */
export interface BackendStatus {
  reachable: boolean | undefined;
  checking: boolean;
  failures: number;
}

const NOT_YET_KNOWN: BackendStatus = { reachable: undefined, checking: true, failures: 0 };
const DEMO: BackendStatus = { reachable: true, checking: false, failures: 0 };

export const useBackendStatus = create<BackendStatus>(() => (DEMO_MODE ? DEMO : NOT_YET_KNOWN));

export function reportRequest(outcome: RequestOutcome) {
  useBackendStatus.setState((status) => afterRequest(status, outcome));
}

export function recheckBackend() {
  if (!DEMO_MODE) useBackendStatus.setState({ checking: true });
}

function afterRequest(status: BackendStatus, outcome: RequestOutcome): BackendStatus {
  if (outcome === 'answered') return { reachable: true, checking: false, failures: 0 };
  const failures = status.failures + 1;
  const unreachable =
    status.checking || status.reachable === false || failures >= UNREACHABLE_AFTER_FAILURES;
  return { reachable: !unreachable, checking: false, failures };
}
