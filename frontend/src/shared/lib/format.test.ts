import { afterEach, expect, test, vi } from 'vitest';

import { formatExactTime } from './format';

afterEach(() => vi.unstubAllEnvs());

test('shouldNameTheUtcDayWhenItIsNotTheLocalDay', () => {
  vi.stubEnv('TZ', 'Europe/Paris');

  expect(formatExactTime('2026-12-08T23:30:12Z')).toBe(
    'Wed 9 Dec 2026, 00:30:12 (Tue 8 Dec 23:30:12 UTC)',
  );
});

test('shouldGiveTheTimeOnceWhenTheLocalTimeIsUtc', () => {
  vi.stubEnv('TZ', 'UTC');

  expect(formatExactTime('2026-12-08T12:55:35Z')).toBe('Tue 8 Dec 2026, 12:55:35 UTC');
});
