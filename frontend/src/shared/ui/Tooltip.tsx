import * as RadixTooltip from '@radix-ui/react-tooltip';
import { type ReactElement, type ReactNode, useLayoutEffect, useRef, useState } from 'react';

export const TOOLTIP_DELAY_MS = 300;

export function TooltipProvider({ children }: { children: ReactNode }) {
  return (
    <RadixTooltip.Provider delayDuration={TOOLTIP_DELAY_MS} skipDelayDuration={TOOLTIP_DELAY_MS}>
      {children}
    </RadixTooltip.Provider>
  );
}

interface TooltipProps {
  content: ReactNode;
  children: ReactElement;
  side?: 'top' | 'bottom';
  align?: 'start' | 'center';
  offset?: number;
  shown?: boolean;
  onlyWhenTruncated?: boolean;
}

export function Tooltip({
  content,
  children,
  side = 'top',
  align = 'center',
  offset = 6,
  shown = false,
  onlyWhenTruncated = false,
}: TooltipProps) {
  const trigger = useRef<HTMLButtonElement>(null);
  const [hovered, setHovered] = useState(false);
  const [forced, setForced] = useState(false);
  const allowed = () => !onlyWhenTruncated || isTruncated(trigger.current);

  useLayoutEffect(() => {
    setForced(shown && (!onlyWhenTruncated || isTruncated(trigger.current)));
  }, [shown, onlyWhenTruncated]);

  if (content == null || content === false) return children;

  return (
    <RadixTooltip.Root
      open={hovered || forced}
      onOpenChange={(open) => setHovered(open && allowed())}
    >
      <RadixTooltip.Trigger asChild ref={trigger}>
        {children}
      </RadixTooltip.Trigger>
      <RadixTooltip.Portal>
        <RadixTooltip.Content
          side={side}
          align={align}
          sideOffset={offset}
          collisionPadding={8}
          className="z-50 max-w-[min(36rem,calc(100vw-16px))] break-words rounded-md border border-cmd-line-strong bg-cmd-raised px-2 py-1 font-mono text-xs tabular-nums text-cmd-fg"
        >
          {content}
        </RadixTooltip.Content>
      </RadixTooltip.Portal>
    </RadixTooltip.Root>
  );
}

function isTruncated(element: HTMLElement | null) {
  return element != null && element.scrollWidth > element.clientWidth;
}
