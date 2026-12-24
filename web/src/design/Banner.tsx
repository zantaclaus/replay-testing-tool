import type { ReactNode } from 'react';
import styles from './Banner.module.css';
import { classNames } from './classNames';

type Props = {
  tone: 'info' | 'warn' | 'red';
  /** The round mark at the start: an icon, or a live dot. */
  icon: ReactNode;
  title: string;
  children?: ReactNode;
  actions?: ReactNode;
  /** A banner that reports something still changing is a status; one that ended badly is not announced again. */
  live?: boolean;
  /** One slim line, with the words after the title pushed to the far end. */
  compact?: boolean;
};

/** A tinted band across the page that says how the whole thing stands. */
export function Banner({
  tone,
  icon,
  title,
  children,
  actions,
  live = false,
  compact = false,
}: Props) {
  return (
    <div
      role={live ? 'status' : 'note'}
      className={classNames(styles.banner, styles[tone], compact && styles.compact)}
    >
      <span className={styles.icon} aria-hidden="true">
        {icon}
      </span>
      <div className={styles.words}>
        <b className={styles.title}>{title}</b>
        {children && <span>{children}</span>}
      </div>
      {actions && <div className={styles.actions}>{actions}</div>}
    </div>
  );
}
