import { classNames } from './classNames';
import { Fill } from './motion';
import styles from './ProgressBar.module.css';
import type { Tone } from './tone';
import tones from './tone.module.css';

type Props = {
  /** What is progressing, for screen readers. */
  label: string;
  /** From 0 to 1. */
  share: number;
  tone: Tone;
  width?: number | string;
};

export function ProgressBar({ label, share, tone, width = '100%' }: Props) {
  return (
    <span
      role="progressbar"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(share * 100)}
      className={classNames(styles.track, tones[tone])}
      style={{ width }}
    >
      <Fill share={share} className={styles.fill} />
    </span>
  );
}
