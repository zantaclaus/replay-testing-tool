import { classNames } from './classNames';
import styles from './LiveDot.module.css';
import type { Tone } from './tone';
import tones from './tone.module.css';

/** A dot that pulses while what it stands beside is still changing. */
export function LiveDot({ tone }: { tone: Tone | 'white' }) {
  return (
    <span
      className={classNames(styles.dot, tone === 'white' ? styles.white : tones[tone])}
      aria-hidden="true"
    />
  );
}
