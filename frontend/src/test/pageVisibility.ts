import { act } from '@testing-library/react';
import { onTestFinished, vi } from 'vitest';

export function hidePage() {
  setVisibility('hidden');
}

export function showPage() {
  setVisibility('visible');
}

export function blurPage() {
  const hasFocus = vi.spyOn(document, 'hasFocus').mockReturnValue(false);
  onTestFinished(() => hasFocus.mockRestore());
  act(() => {
    window.dispatchEvent(new FocusEvent('blur'));
  });
}

function setVisibility(state: DocumentVisibilityState) {
  const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue(state);
  onTestFinished(() => visibility.mockRestore());
  act(() => {
    document.dispatchEvent(new Event('visibilitychange', { bubbles: true }));
  });
}
