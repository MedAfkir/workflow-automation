import type { Freshness } from '@/shared/hooks/useRefreshingQuery';
import { formatClockTime } from '@/shared/lib/format';

export function FreshnessIndicator({ freshness }: { freshness: Freshness }) {
  return (
    <span
      role="status"
      className="inline-flex items-center gap-1.5 whitespace-nowrap font-mono text-xs"
    >
      {freshness.status === 'up-to-date' && (
        <>
          <span className="h-1.5 w-1.5 rounded-full bg-run-success" aria-hidden />
          <span className="text-cmd-fg-mute">up to date</span>
        </>
      )}
      {freshness.status === 'updating' && <span className="text-cmd-fg-mute">updating...</span>}
      {freshness.status === 'stale' && (
        <span className="tabular-nums text-run-waiting">
          stale since {formatClockTime(freshness.since)}
        </span>
      )}
    </span>
  );
}
