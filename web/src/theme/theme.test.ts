import { act, renderHook } from '@testing-library/react';
import page from '../../index.html?raw';
import { type Theme, themeStorageKey, useTheme } from './theme';

/** Stands in for the system setting, which a test can change while the page is open. */
function systemSetTo(initial: Theme) {
  let setting = initial;
  const changes = new EventTarget();
  vi.spyOn(window, 'matchMedia').mockImplementation((query) => {
    const system: Pick<
      MediaQueryList,
      'matches' | 'media' | 'addEventListener' | 'removeEventListener'
    > = {
      get matches() {
        return query === `(prefers-color-scheme: ${setting})`;
      },
      media: query,
      addEventListener: changes.addEventListener.bind(changes),
      removeEventListener: changes.removeEventListener.bind(changes),
    };
    return system as MediaQueryList;
  });
  return {
    changeTo(next: Theme) {
      setting = next;
      changes.dispatchEvent(new Event('change'));
    },
  };
}

const openPage = () => renderHook(() => useTheme());
const themeOnPage = () => document.documentElement.dataset.theme;

it('shows the theme the system asks for until the reader picks one', () => {
  systemSetTo('dark');

  const { result } = openPage();

  expect(result.current[0]).toBe('dark');
  expect(themeOnPage()).toBe('dark');
});

it('follows the system when its setting changes while the page is open', () => {
  const system = systemSetTo('light');
  const { result } = openPage();

  act(() => {
    system.changeTo('dark');
  });

  expect(result.current[0]).toBe('dark');
  expect(themeOnPage()).toBe('dark');
});

it('switches to the other theme and remembers the pick', () => {
  systemSetTo('light');
  const { result } = openPage();

  act(() => {
    result.current[1]();
  });

  expect(result.current[0]).toBe('dark');
  expect(themeOnPage()).toBe('dark');
  expect(localStorage.getItem(themeStorageKey)).toBe('dark');
});

it('keeps the theme the reader picked, whatever the system asks for', () => {
  localStorage.setItem(themeStorageKey, 'light');
  const system = systemSetTo('dark');

  const { result } = openPage();
  act(() => {
    system.changeTo('light');
    system.changeTo('dark');
  });

  expect(result.current[0]).toBe('light');
  expect(themeOnPage()).toBe('light');
});

it('follows the system when what was remembered is not a theme', () => {
  localStorage.setItem(themeStorageKey, 'sepia');
  systemSetTo('dark');

  const { result } = openPage();

  expect(result.current[0]).toBe('dark');
});

describe('in a browser that refuses to remember', () => {
  beforeEach(() => {
    const refuse = () => {
      throw new DOMException('The operation is insecure.', 'SecurityError');
    };
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(refuse);
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(refuse);
  });

  it('still switches', () => {
    systemSetTo('light');
    const { result } = openPage();

    act(() => {
      result.current[1]();
    });

    expect(result.current[0]).toBe('dark');
  });

  it('keeps the pick for as long as the page is open, whatever the system asks for', () => {
    const system = systemSetTo('light');
    const { result } = openPage();

    act(() => {
      result.current[1]();
    });
    act(() => {
      system.changeTo('dark');
      system.changeTo('light');
    });

    expect(result.current[0]).toBe('dark');
    expect(themeOnPage()).toBe('dark');
  });
});

describe('before the first paint, index.html', () => {
  const [script] = new DOMParser().parseFromString(page, 'text/html').scripts;
  const paintFirstFrame = () => {
    delete document.documentElement.dataset.theme;
    window.eval(script?.text ?? '');
  };

  it('sets the theme the reader picked', () => {
    localStorage.setItem(themeStorageKey, 'dark');
    systemSetTo('light');

    paintFirstFrame();

    expect(themeOnPage()).toBe('dark');
  });

  it('sets the theme the system asks for when the reader has not picked', () => {
    systemSetTo('dark');

    paintFirstFrame();

    expect(themeOnPage()).toBe('dark');
  });
});
