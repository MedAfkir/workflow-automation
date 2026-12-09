import { ChevronRight } from 'lucide-react';
import { forwardRef, type KeyboardEvent, memo, useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router-dom';

import { isExecutionLive } from '@/features/executions/lib/state';
import { type Waiting, waitingOf } from '@/features/executions/lib/waiting';
import type { ExecutionState, ExecutionSummary } from '@/features/executions/types';
import { onEverySecond } from '@/shared/lib/clock';
import { cn } from '@/shared/lib/cn';
import {
  exactTimeParts,
  formatDuration,
  formatExactTime,
  relativeTime,
  shortId,
} from '@/shared/lib/format';
import { lastInputWasPointer } from '@/shared/lib/lastInput';
import { SkeletonBar } from '@/shared/ui/Table';
import { Tooltip, TOOLTIP_DELAY_MS } from '@/shared/ui/Tooltip';

import { ROW_GRID } from './grid';
import { StatusBadge } from './StatusBadge';

interface ExecutionRowProps {
  execution: ExecutionSummary;
  stacked?: boolean;
  active: boolean;
  tabIndex: number;
  onFocus: () => void;
}

const ROW_PADDING_Y_PX = 10;
const TOOLTIP_OFFSET_PX = ROW_PADDING_Y_PX + 2;

const SELECTED_STATE_TEXT: Partial<Record<ExecutionState, string>> = {
  FAILED: 'text-run-failed-strong',
  KILLED: 'text-run-killed-strong',
};

export const ExecutionRow = forwardRef<HTMLAnchorElement, ExecutionRowProps>(function ExecutionRow(
  { execution, stacked = false, active, tabIndex, onFocus },
  ref,
) {
  const now = useNow(execution);
  const tooltips = useTooltipsOnFocus();
  const exactId = useId();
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
  const secondary = secondaryText(active);
  const cause = execution.failureCause;
  const causeLabel = cause
    ? `, ${cause.taskId} attempt ${cause.attempt} of ${cause.maxAttempts}`
    : '';
  const exact = exactMomentOf(execution, waiting);

  return (
    <Link
      ref={ref}
      to={`/executions/${execution.id}`}
      tabIndex={tabIndex}
      onFocus={() => {
        onFocus();
        if (!lastInputWasPointer()) tooltips.onFocus();
      }}
      onBlur={tooltips.onBlur}
      onKeyDown={tooltips.onKeyDown}
      aria-label={`${execution.workflowKey}, ${execution.state.toLowerCase()}${causeLabel}, ${when}`}
      aria-describedby={exact ? exactId : undefined}
      className={cn(
        'group px-6 py-2.5',
        stacked ? 'flex flex-col gap-1' : cn('grid items-center gap-4', ROW_GRID),
        'border-b border-cmd-line outline-none transition-colors',
        'focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-cmd-accent',
        active
          ? isFail
            ? 'bg-cmd-fail-wash-sel'
            : 'bg-cmd-sel'
          : isFail
            ? 'bg-cmd-fail-wash hover:bg-cmd-fail-wash-hover'
            : 'hover:bg-cmd-hover',
      )}
    >
      {stacked ? (
        <>
          <div className="flex min-w-0 items-center gap-2">
            <StatusBadge
              state={execution.state}
              className={active ? SELECTED_STATE_TEXT[execution.state] : undefined}
            />
            {cause && (
              <FailureCause cause={cause} className={cn('min-w-0 shrink-[999]', secondary)} />
            )}
            <StartedCell
              execution={execution}
              now={now}
              active={active}
              tooltipShown={tooltips.shown}
              stacked
            />
          </div>

          <WorkflowKey
            workflowKey={execution.workflowKey}
            tooltipShown={tooltips.shown}
            className="[overflow-wrap:anywhere]"
          />

          {execution.errorMessage ? (
            <div
              className={cn(
                'line-clamp-2 font-mono text-xs [overflow-wrap:anywhere]',
                active ? 'text-run-failed-strong' : 'text-run-failed',
              )}
            >
              {execution.errorMessage}
            </div>
          ) : (
            <div className="flex gap-4 font-mono text-xs">
              <div className={cn('min-w-0 truncate', secondary)}>
                {execution.workflowNamespace}
                <span className="mx-1.5 text-cmd-line-strong">-</span>
                rev {execution.workflowRevision}
              </div>
              {duration && (
                <div className="ml-auto shrink-0 tabular-nums text-cmd-fg-dim">{duration}</div>
              )}
            </div>
          )}
        </>
      ) : (
        <>
          <div className="min-w-0">
            <StatusBadge
              state={execution.state}
              className={active ? SELECTED_STATE_TEXT[execution.state] : undefined}
            />
            {cause && <FailureCause cause={cause} className={cn('mt-0.5', secondary)} />}
          </div>

          <div className="min-w-0">
            <WorkflowKey
              workflowKey={execution.workflowKey}
              tooltipShown={tooltips.shown}
              className="truncate"
            />
            <div className={cn('mt-0.5 truncate font-mono text-xs', secondary)}>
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
                  <span className={active ? 'text-run-failed-strong' : 'text-run-failed'}>
                    {execution.errorMessage.length > 72
                      ? execution.errorMessage.slice(0, 72) + '...'
                      : execution.errorMessage}
                  </span>
                </>
              )}
            </div>
          </div>

          <StartedCell
            execution={execution}
            now={now}
            active={active}
            tooltipShown={tooltips.shown}
            stacked={false}
          />

          <div className="font-mono text-xs tabular-nums text-cmd-fg-dim">{duration ?? '-'}</div>

          <ChevronRight
            className={cn(
              'h-3.5 w-3.5 text-cmd-fg-mute transition-opacity',
              'opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100',
            )}
            aria-hidden
          />
        </>
      )}

      {exact && (
        <span id={exactId} className="sr-only">
          {exact.lead && `${exact.lead} `}
          {formatExactTime(exact.at)}
        </span>
      )}
    </Link>
  );
});

function FailureCause({
  cause,
  className,
}: {
  cause: NonNullable<ExecutionSummary['failureCause']>;
  className: string;
}) {
  return (
    <div className={cn('flex gap-1 font-mono text-xs', className)}>
      <span className="truncate">{cause.taskId}</span>{' '}
      <span className="shrink-0 tabular-nums">
        {cause.attempt}/{cause.maxAttempts}
      </span>
    </div>
  );
}

export function ExecutionRowSkeleton({ stacked = false }: { stacked?: boolean }) {
  if (stacked) {
    return (
      <>
        <SkeletonBar className="w-20" />
        <SkeletonBar className="w-12" />
        <SkeletonBar className="col-span-2 mt-1.5 w-40" />
        <SkeletonBar className="mt-1.5 h-2 w-56" />
      </>
    );
  }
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

const WorkflowKey = memo(function WorkflowKey({
  workflowKey,
  tooltipShown,
  className,
}: {
  workflowKey: string;
  tooltipShown: boolean;
  className: string;
}) {
  return (
    <Tooltip
      content={workflowKey}
      side="top"
      align="start"
      offset={TOOLTIP_OFFSET_PX}
      shown={tooltipShown}
      onlyWhenTruncated
    >
      <div className={cn('font-mono text-base font-medium text-cmd-fg', className)}>
        {workflowKey}
      </div>
    </Tooltip>
  );
});

const StartedCell = memo(function StartedCell({
  execution,
  now,
  active,
  tooltipShown,
  stacked,
}: {
  execution: ExecutionSummary;
  now: number;
  active: boolean;
  tooltipShown: boolean;
  stacked: boolean;
}) {
  const waiting = waitingOf(execution, now);
  const exact = exactMomentOf(execution, waiting);
  return (
    <Tooltip
      content={exact && <ExactTime {...exact} />}
      side={stacked ? 'top' : 'bottom'}
      align="start"
      offset={TOOLTIP_OFFSET_PX}
      shown={tooltipShown}
    >
      <div
        className={cn(
          'flex min-w-0 font-mono text-xs tabular-nums',
          stacked ? 'ml-auto whitespace-nowrap' : 'flex-col justify-center self-stretch',
          waiting?.kind === 'queued' && waiting.late ? 'text-run-waiting' : 'text-cmd-fg-dim',
        )}
      >
        {waiting?.kind === 'suspended' ? (
          <>
            <div className="shrink-0">suspended</div>
            <div
              className={cn(
                'truncate',
                !stacked && 'mt-0.5',
                waiting.late ? 'text-run-waiting' : secondaryText(active),
              )}
            >
              {stacked && <span className="mx-1.5 text-cmd-line-strong">-</span>}
              {waiting.text}
            </div>
          </>
        ) : (
          (waiting?.text ?? relativeTime(execution.startedAt, now))
        )}
      </div>
    </Tooltip>
  );
});

function secondaryText(active: boolean) {
  return active ? 'text-cmd-fg-dim' : 'text-cmd-fg-mute group-hover:text-cmd-fg-dim';
}

interface ExactMoment {
  lead?: string;
  at: string;
}

function exactMomentOf(execution: ExecutionSummary, waiting: Waiting | null): ExactMoment | null {
  return waiting?.exact ?? (execution.startedAt ? { at: execution.startedAt } : null);
}

function ExactTime({ lead, at }: ExactMoment) {
  const { local, utc } = exactTimeParts(at);
  return (
    <>
      {lead && `${lead} `}
      {local} <span className="text-cmd-fg-dim">{utc}</span>
    </>
  );
}

function useTooltipsOnFocus() {
  const [shown, setShown] = useState(false);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(timer.current), []);
  const hide = () => {
    clearTimeout(timer.current);
    setShown(false);
  };
  return {
    shown,
    onFocus: () => {
      clearTimeout(timer.current);
      timer.current = setTimeout(() => setShown(true), TOOLTIP_DELAY_MS);
    },
    onBlur: hide,
    onKeyDown: (event: KeyboardEvent) => {
      if (event.key === 'Escape') hide();
    },
  };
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
