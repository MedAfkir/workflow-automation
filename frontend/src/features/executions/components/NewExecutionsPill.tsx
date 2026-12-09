import { ArrowUp } from 'lucide-react';

interface NewExecutionsPillProps {
  count: number;
  limit: number;
}

export function NewExecutionsPill({ count, limit }: NewExecutionsPillProps) {
  return (
    <span aria-live="polite" className="flex">
      {count > 0 && (
        <span className="-my-0.5 inline-flex items-center gap-1 whitespace-nowrap rounded-full border border-cmd-line-strong bg-cmd-bg px-2 py-0.5 font-mono text-xs normal-case leading-none tracking-normal text-cmd-fg motion-safe:animate-log-fade-in">
          <ArrowUp className="h-3 w-3 shrink-0 text-cmd-fg-dim" aria-hidden />
          {label(count, limit)}
        </span>
      )}
    </span>
  );
}

function label(count: number, limit: number) {
  if (count >= limit) return `${limit}+ new executions`;
  return count === 1 ? '1 new execution' : `${count} new executions`;
}
