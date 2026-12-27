import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';

// Tests see the pages as a reader who asked for reduced motion does: every value is final at once.
window.matchMedia = (query: string) => {
  const reader: Pick<
    MediaQueryList,
    'matches' | 'media' | 'addEventListener' | 'removeEventListener'
  > = {
    matches: query.includes('prefers-reduced-motion'),
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  };
  return reader as MediaQueryList;
};

// jsdom lays nothing out, so it has nothing to scroll.
Element.prototype.scrollIntoView = () => undefined;

afterEach(() => {
  cleanup();
  localStorage.clear();
});
