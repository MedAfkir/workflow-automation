import { useState } from 'react';

import type { ExecutionSummary } from '../types';

interface Held {
  rows: ExecutionSummary[];
  answer: ExecutionSummary[];
}

export function useRowsHeldUnderPointer(answer: ExecutionSummary[]) {
  const [held, setHeld] = useState<Held | null>(null);
  if (held && held.answer !== answer) setHeld({ rows: withLatest(held.rows, answer), answer });

  const rows = held ? withLatest(held.rows, answer) : answer;
  const inAnswer = new Set(answer.map((e) => e.id));
  const onScreen = new Set(rows.map((e) => e.id));

  return {
    rows,
    newCount: answer.filter((e) => !onScreen.has(e.id)).length,
    leftTheList: (id: string) => !inAnswer.has(id),
    hold: () => setHeld((current) => current ?? { rows: answer, answer }),
    release: () => setHeld(null),
  };
}

function withLatest(rows: ExecutionSummary[], answer: ExecutionSummary[]) {
  const latest = new Map(answer.map((e) => [e.id, e]));
  return rows.map((e) => latest.get(e.id) ?? e);
}
