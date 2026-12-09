import { useLayoutEffect, useRef, useState } from 'react';

export interface OpenedRow {
  executionId: string;
  rowTop: number;
  scrollTop: number;
}

export function useBackToTheOpenedRow(
  openedRow: OpenedRow | undefined,
  rowOf: (executionId: string) => HTMLElement | undefined,
) {
  const listRef = useRef<HTMLDivElement>(null);
  const [returnTo] = useState(openedRow);

  useLayoutEffect(() => {
    const list = listRef.current;
    if (!returnTo || !list) return;
    list.scrollTop = returnTo.scrollTop;
    const row = rowOf(returnTo.executionId);
    if (!row) return;
    list.scrollTop += topWithin(list, row) - returnTo.rowTop;
    row.focus({ preventScroll: true });
  }, [returnTo, rowOf]);

  const positionOf = (executionId: string): OpenedRow => {
    const list = listRef.current;
    const row = rowOf(executionId);
    return {
      executionId,
      rowTop: list && row ? topWithin(list, row) : 0,
      scrollTop: list?.scrollTop ?? 0,
    };
  };

  return { listRef, positionOf };
}

function topWithin(list: HTMLElement, row: HTMLElement) {
  return row.getBoundingClientRect().top - list.getBoundingClientRect().top;
}
