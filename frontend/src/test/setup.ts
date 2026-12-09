import { cleanup } from '@testing-library/react';
import { afterEach, vi } from 'vitest';

letTestingLibraryMoveFakeTimers();
fillJsdomGaps();

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function letTestingLibraryMoveFakeTimers() {
  Object.assign(globalThis, {
    jest: { advanceTimersByTime: (ms: number) => vi.advanceTimersByTime(ms) },
  });
}

function fillJsdomGaps() {
  class ResizeObserverThatNeverReports {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  Object.assign(globalThis, { ResizeObserver: ResizeObserverThatNeverReports });
  Element.prototype.scrollIntoView = () => {};
}
