import type { Theme } from '../theme/theme';
import { otherTheme } from '../theme/theme';
import { classNames } from './classNames';
import { IconButton } from './IconButton';
import { MoonIcon, SearchIcon, SunIcon } from './icons';
import type { Tone } from './tone';
import tones from './tone.module.css';
import styles from './Topbar.module.css';

type Props = {
  onSearch: () => void;
  theme: Theme;
  onToggleTheme: () => void;
  /** How the service stands, in two words; nothing until readiness is known. */
  service?: { label: string; tone: Tone };
};

export function Topbar({ onSearch, theme, onToggleTheme, service }: Props) {
  return (
    <header className={styles.topbar}>
      <button
        type="button"
        className={styles.search}
        onClick={onSearch}
        aria-keyshortcuts="Meta+K Control+K"
      >
        <SearchIcon size={18} />
        <span>Search replays</span>
        <kbd className={styles.key}>⌘K</kbd>
      </button>
      <IconButton aria-label={`Switch to ${otherTheme(theme)} theme`} onClick={onToggleTheme}>
        {theme === 'dark' ? <SunIcon size={18} /> : <MoonIcon size={18} />}
      </IconButton>
      {service && (
        <span role="status" className={classNames(styles.service, tones[service.tone])}>
          <span className={styles.dot} aria-hidden="true" />
          {service.label}
        </span>
      )}
    </header>
  );
}
