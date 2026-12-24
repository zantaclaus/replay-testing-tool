import type { ReactNode } from 'react';
import { classNames } from './classNames';
import { CheckIcon, WarningIcon } from './icons';
import styles from './Notice.module.css';

type Props = {
  tone: 'good' | 'bad' | 'warn' | 'neutral';
  children: ReactNode;
};

/** One line that says how something stands. A bad one is announced at once; a warning is boxed. */
export function Notice({ tone, children }: Props) {
  return (
    <p
      role={tone === 'bad' ? 'alert' : 'status'}
      className={classNames(styles.notice, styles[tone])}
    >
      {tone === 'good' && <CheckIcon />}
      {(tone === 'bad' || tone === 'warn') && <WarningIcon />}
      <span>{children}</span>
    </p>
  );
}
