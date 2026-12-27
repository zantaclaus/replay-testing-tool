import type { ReactNode } from 'react';
import { classNames } from './classNames';
import styles from './Field.module.css';

type Props = {
  label: string;
  /** The id of the control inside, which the label names. */
  htmlFor: string;
  /** The line under the field; with `invalid` it turns red and is announced at once. */
  hint?: ReactNode;
  invalid?: boolean;
  className?: string;
  children: ReactNode;
};

/** The outlined box with its label sitting on the top edge. */
export function Field({ label, htmlFor, hint, invalid = false, className, children }: Props) {
  return (
    <div className={classNames(styles.field, invalid && styles.invalid, className)}>
      <div className={styles.box}>
        <label id={`${htmlFor}-label`} htmlFor={htmlFor} className={styles.label}>
          {label}
        </label>
        {children}
      </div>
      {hint && (
        <span id={`${htmlFor}-hint`} role={invalid ? 'alert' : undefined} className={styles.hint}>
          {hint}
        </span>
      )}
    </div>
  );
}
