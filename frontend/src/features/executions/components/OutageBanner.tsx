import { Unplug } from 'lucide-react';

import { RetryNowButton, type RetryProps } from './RetryNowButton';

export function OutageBanner({ retrying, onRetry }: RetryProps) {
  return (
    <div className="flex shrink-0 flex-wrap items-center gap-x-3 gap-y-2 border-b border-cmd-line bg-cmd-surface px-6 py-2">
      <Unplug className="h-3.5 w-3.5 shrink-0 text-run-waiting" aria-hidden />
      <p role="alert" className="flex-1 font-mono text-sm text-cmd-fg">
        Can't reach the API <span className="text-cmd-fg-dim">{'\u00b7'} retrying every 5s</span>
      </p>
      <RetryNowButton retrying={retrying} onRetry={onRetry} />
    </div>
  );
}
