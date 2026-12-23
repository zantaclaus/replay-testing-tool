import { classNames } from './classNames';
import { SearchIcon } from './icons';
import { LiveDot } from './LiveDot';
import type { Tone } from './tone';
import tones from './tone.module.css';
import styles from './Topbar.module.css';

type Props = {
  onSearch: () => void;
  /** How the service stands, in two words; nothing until readiness is known. */
  service?: { label: string; tone: Tone };
};

export function Topbar({ onSearch, service }: Props) {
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
      {service && (
        <span role="status" className={classNames(styles.service, tones[service.tone])}>
          <LiveDot tone={service.tone} />
          {service.label}
        </span>
      )}
    </header>
  );
}
