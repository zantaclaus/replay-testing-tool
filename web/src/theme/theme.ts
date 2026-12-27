import { useEffect, useState } from 'react';

export type Theme = 'light' | 'dark';

/** Where the reader's pick is kept; index.html reads the same key before the first paint. */
export const themeStorageKey = 'replay-tool.theme';

const systemPrefersDark = '(prefers-color-scheme: dark)';

/** The theme the reader picked in this browser, if they ever did and the browser kept it. */
function pickedTheme(): Theme | undefined {
  try {
    const picked = localStorage.getItem(themeStorageKey);
    return picked === 'light' || picked === 'dark' ? picked : undefined;
  } catch {
    return undefined;
  }
}

function rememberTheme(theme: Theme) {
  try {
    localStorage.setItem(themeStorageKey, theme);
  } catch {
    // A browser that refuses storage still switches; it only forgets the pick on reload.
  }
}

const systemTheme = (): Theme => (window.matchMedia(systemPrefersDark).matches ? 'dark' : 'light');

export const otherTheme = (theme: Theme): Theme => (theme === 'dark' ? 'light' : 'dark');

/**
 * The theme on screen and a way to switch to the other one, which is then remembered. Until the reader picks, the
 * theme is the one their system asks for, also when that changes while the page is open.
 */
export function useTheme(): [theme: Theme, toggleTheme: () => void] {
  const [picked, setPicked] = useState(pickedTheme);
  const [ofSystem, setOfSystem] = useState(systemTheme);
  const theme = picked ?? ofSystem;

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
  }, [theme]);

  useEffect(() => {
    const system = window.matchMedia(systemPrefersDark);
    const followSystem = () => {
      setOfSystem(systemTheme());
    };
    system.addEventListener('change', followSystem);
    return () => {
      system.removeEventListener('change', followSystem);
    };
  }, []);

  const toggleTheme = () => {
    const next = otherTheme(theme);
    rememberTheme(next);
    setPicked(next);
  };

  return [theme, toggleTheme];
}
