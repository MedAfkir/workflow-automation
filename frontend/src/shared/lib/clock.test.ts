import { beforeEach, expect, test, vi } from 'vitest';

import { onEverySecond } from './clock';

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-08T12:00:00Z') });
});

test('shouldGiveEveryListenerTheSameTimeFromOneTimer', () => {
  const first: number[] = [];
  const second: number[] = [];
  const stopFirst = onEverySecond((now) => first.push(now));
  const stopSecond = onEverySecond((now) => second.push(now));

  vi.advanceTimersByTime(2_000);

  expect(vi.getTimerCount()).toBe(1);
  expect(first).toEqual([Date.parse('2026-12-08T12:00:01Z'), Date.parse('2026-12-08T12:00:02Z')]);
  expect(second).toEqual(first);
  stopFirst();
  stopSecond();
});

test('shouldStopTheTimerWhenTheLastListenerLeaves', () => {
  const ticks: number[] = [];
  const stopFirst = onEverySecond(() => {});
  const stopSecond = onEverySecond((now) => ticks.push(now));

  stopFirst();
  vi.advanceTimersByTime(1_000);
  expect(ticks).toHaveLength(1);
  stopSecond();

  expect(vi.getTimerCount()).toBe(0);
});
