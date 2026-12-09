import type { ExecutionSummary } from '@/features/executions/types';

const LATE_AFTER_MS = 2 * 60_000;
const DAY_MS = 86_400_000;
const NAMED_DAYS_AROUND_TODAY = 6;
const WEEKDAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

export interface Waiting {
  kind: 'queued' | 'suspended';
  text: string;
  late: boolean;
}

export function waitingOf(execution: ExecutionSummary, now: number): Waiting | null {
  if (execution.state !== 'CREATED') return null;
  if (execution.resumesAt) return suspended(new Date(execution.resumesAt), now);
  if (execution.startedAt) return null;
  const waited = Math.max(0, now - new Date(execution.createdAt).getTime());
  return { kind: 'queued', text: `queued ${formatWaited(waited)}`, late: waited > LATE_AFTER_MS };
}

function suspended(resumesAt: Date, now: number): Waiting {
  const late = now - resumesAt.getTime() > LATE_AFTER_MS;
  const when = formatDayAndTime(resumesAt, new Date(now));
  return { kind: 'suspended', text: late ? `overdue since ${when}` : `resumes ${when}`, late };
}

function formatWaited(ms: number): string {
  if (ms < 60_000) return `${Math.floor(ms / 1000)}s`;
  if (ms < 3_600_000) return `${Math.floor(ms / 60_000)}m`;
  if (ms < DAY_MS) return `${Math.floor(ms / 3_600_000)}h`;
  return `${Math.floor(ms / DAY_MS)}d`;
}

function formatDayAndTime(d: Date, today: Date): string {
  const days = calendarDaysBetween(today, d);
  const day =
    days === 0
      ? 'today'
      : Math.abs(days) <= NAMED_DAYS_AROUND_TODAY
        ? WEEKDAYS[d.getDay()]
        : `${d.getDate()} ${MONTHS[d.getMonth()]}`;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${day} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function calendarDaysBetween(from: Date, to: Date): number {
  const midnight = (d: Date) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  return Math.round((midnight(to) - midnight(from)) / DAY_MS);
}
