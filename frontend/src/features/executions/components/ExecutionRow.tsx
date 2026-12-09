import { ChevronRight } from 'lucide-react';
import { forwardRef, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';

import { isExecutionLive } from '@/features/executions/lib/state';
import { waitingOf } from '@/features/executions/lib/waiting';
import type { ExecutionSummary } from '@/features/executions/types';
import { onEverySecond } from '@/shared/lib/clock';
import { cn } from '@/shared/lib/cn';
import { formatDuration, relativeTime, shortId } from '@/shared/lib/format';
import { SkeletonBar } from '@/shared/ui/Table';

import { ROW_GRID } from './grid';
import { StatusBadge } from './StatusBadge';

interface ExecutionRowProps {
  execution: ExecutionSummary;
  active: boolean;
  tabIndex: number;
  onFocus: () => void;
}

export const ExecutionRow = forwardRef<HTMLAnchorElement, ExecutionRowProps>(function ExecutionRow(
  { execution, active, tabIndex, onFocus },
  ref,
) {
  const now = useNow(execution);
  const duration =
    execution.startedAt &&
    formatDuration(
      (execution.endedAt ? new Date(execution.endedAt).getTime() : now) -
        new Date(execution.startedAt).getTime(),
    );
  const started = execution.startedAt ? relativeTime(execution.startedAt, now) : '-';
  const waiting = waitingOf(execution, now);
  const when = !waiting
    ? `started ${started}`
    : waiting.kind === 'suspended'
      ? `suspended, ${waiting.text}`
      : waiting.text;
  const isFail = execution.state === 'FAILED' || execution.state === 'KILLED';
  const cause = execution.failureCause;
  const causeLabel = cause
    ? `, ${cause.taskId} attempt ${cause.attempt} of ${cause.maxAttempts}`
    : '';

  return (
    <Link
      ref={ref}
      to={`/executions/${execution.id}`}
      tabIndex={tabIndex}
      onFocus={onFocus}
      aria-label={`${execution.workflowKey}, ${execution.state.toLowerCase()}${causeLabel}, ${when}`}
      className={cn(
        'group grid items-center gap-4 px-6 py-2.5',
        ROW_GRID,
        'border-b border-cmd-line outline-none transition-colors',
        'focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-cmd-accent',
        active
          ? 'bg-cmd-sel'
          : isFail
            ? 'bg-cmd-fail-wash hover:bg-cmd-fail-wash-hover'
            : 'hover:bg-cmd-hover',
      )}
    >
      <div className="min-w-0">
        <StatusBadge state={execution.state} />
        {cause && (
          <div className="mt-0.5 flex gap-1 font-mono text-xs text-cmd-fg-mute group-hover:text-cmd-fg-dim">
            <span className="truncate">{cause.taskId}</span>{' '}
            <span className="shrink-0 tabular-nums">
              {cause.attempt}/{cause.maxAttempts}
            </span>
          </div>
        )}
      </div>

      <div className="min-w-0">
        <div className="truncate font-mono text-base font-medium text-cmd-fg">
          {execution.workflowKey}
        </div>
        <div className="mt-0.5 truncate font-mono text-xs text-cmd-fg-mute group-hover:text-cmd-fg-dim">
          {execution.workflowNamespace}
          <span className="mx-1.5 text-cmd-line-strong">-</span>
          rev {execution.workflowRevision}
          <span className="mx-1.5 text-cmd-line-strong">-</span>
          {shortId(execution.id)}
          <span className="mx-1.5 text-cmd-line-strong">-</span>
          {execution.triggerType.toLowerCase()}
          {execution.errorMessage && (
            <>
              <span className="mx-1.5 text-cmd-line-strong">-</span>
              <span className="text-run-failed">
                {execution.errorMessage.length > 72
                  ? execution.errorMessage.slice(0, 72) + '...'
                  : execution.errorMessage}
              </span>
            </>
          )}
        </div>
      </div>

      <div
        className={cn(
          'min-w-0 font-mono text-xs tabular-nums',
          waiting?.kind === 'queued' && waiting.late ? 'text-run-waiting' : 'text-cmd-fg-dim',
        )}
        title={execution.startedAt ?? undefined}
      >
        {waiting?.kind === 'suspended' ? (
          <>
            <div>suspended</div>
            <div
              className={cn(
                'mt-0.5 truncate',
                waiting.late ? 'text-run-waiting' : 'text-cmd-fg-mute group-hover:text-cmd-fg-dim',
              )}
            >
              {waiting.text}
            </div>
          </>
        ) : (
          (waiting?.text ?? started)
        )}
      </div>

      <div className="font-mono text-xs tabular-nums text-cmd-fg-dim">{duration ?? '-'}</div>

      <ChevronRight
        className={cn(
          'h-3.5 w-3.5 text-cmd-fg-mute transition-opacity',
          'opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100',
        )}
        aria-hidden
      />
    </Link>
  );
});

export function ExecutionRowSkeleton() {
  return (
    <>
      <SkeletonBar className="w-20" />
      <div className="space-y-1.5">
        <SkeletonBar className="w-40" />
        <SkeletonBar className="h-2 w-56" />
      </div>
      <SkeletonBar className="w-16" />
      <SkeletonBar className="w-10" />
    </>
  );
}

function useNow({ state, startedAt }: ExecutionSummary): number {
  const [now, setNow] = useState(() => Date.now());
  const shownAt = useRef(now);
  useEffect(() => {
    shownAt.current = now;
  }, [now]);
  useEffect(
    () =>
      onEverySecond((next) => {
        const changed =
          isExecutionLive(state) ||
          relativeTime(startedAt, next) !== relativeTime(startedAt, shownAt.current);
        if (changed) setNow(next);
      }),
    [state, startedAt],
  );
  return now;
}
