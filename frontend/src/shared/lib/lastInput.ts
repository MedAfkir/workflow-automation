let lastWasPointer = false;

window.addEventListener(
  'pointerdown',
  () => {
    lastWasPointer = true;
  },
  { capture: true, passive: true },
);

window.addEventListener(
  'keydown',
  (event) => {
    if (!event.altKey && !event.ctrlKey && !event.metaKey) lastWasPointer = false;
  },
  { capture: true, passive: true },
);

export function lastInputWasPointer(): boolean {
  return lastWasPointer;
}
