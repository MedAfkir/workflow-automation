import { cleanup } from '@testing-library/react';
import { afterEach, vi } from 'vitest';

letTestingLibraryMoveFakeTimers();

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function letTestingLibraryMoveFakeTimers() {
  Object.assign(globalThis, {
    jest: { advanceTimersByTime: (ms: number) => vi.advanceTimersByTime(ms) },
  });
}
