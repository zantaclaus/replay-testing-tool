import type { ReactNode } from 'react';
import { classNames } from './classNames';
import styles from './Label.module.css';
import type { Tone } from './tone';
import tones from './tone.module.css';

type Props = {
  tone: Tone | 'dark' | 'accent';
  size?: 'medium' | 'small';
  children: ReactNode;
};

export function Label({ tone, size = 'medium', children }: Props) {
  const toneClass = tone === 'dark' || tone === 'accent' ? styles[tone] : tones[tone];
  return <span className={classNames(styles.label, styles[size], toneClass)}>{children}</span>;
}
