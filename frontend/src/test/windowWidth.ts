const DESKTOP_WIDTH = 1280;

let width = DESKTOP_WIDTH;

export function resizeWindow(px: number) {
  width = px;
}

export function resetWindowWidth() {
  width = DESKTOP_WIDTH;
}

export function matchMediaAtWindowWidth(query: string): MediaQueryList {
  const below = /^\(width < (\d+)px\)$/.exec(query);
  return {
    matches: below !== null && width < Number(below[1]),
    media: query,
    onchange: null,
    addEventListener: () => {},
    removeEventListener: () => {},
    addListener: () => {},
    removeListener: () => {},
    dispatchEvent: () => false,
  };
}
