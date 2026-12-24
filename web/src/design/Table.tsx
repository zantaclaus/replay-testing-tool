import type { ComponentPropsWithoutRef } from 'react';
import { classNames } from './classNames';
import styles from './Table.module.css';
import text from './text.module.css';

type Props = ComponentPropsWithoutRef<'table'> & {
  /** Read by screen readers only: what the rows are. */
  caption: string;
  /** Rows of 52px, not 72px. */
  tight?: boolean;
  minWidth?: number;
  /** Past this height the rows scroll, and the head stays in view. */
  maxHeight?: number;
};

export function Table({
  caption,
  tight = false,
  minWidth,
  maxHeight,
  className,
  children,
  ...table
}: Props) {
  return (
    <div
      className={classNames(styles.scroll, maxHeight !== undefined && styles.capped)}
      style={{ maxHeight }}
    >
      <table
        className={classNames(styles.table, tight && styles.tight, className)}
        style={{ minWidth }}
        {...table}
      >
        <caption className={text.visuallyHidden}>{caption}</caption>
        {children}
      </table>
    </div>
  );
}
