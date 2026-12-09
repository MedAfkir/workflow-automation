const TICK_MS = 1_000;

const listeners = new Set<(now: number) => void>();
let ticking: ReturnType<typeof setInterval> | undefined;

export function onEverySecond(listener: (now: number) => void): () => void {
  listeners.add(listener);
  ticking ??= setInterval(() => {
    const now = Date.now();
    listeners.forEach((notify) => notify(now));
  }, TICK_MS);
  return () => {
    listeners.delete(listener);
    if (listeners.size > 0) return;
    clearInterval(ticking);
    ticking = undefined;
  };
}
