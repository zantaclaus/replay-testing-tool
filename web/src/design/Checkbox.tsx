import type { ComponentPropsWithoutRef, ReactNode } from 'react';
import styles from './Checkbox.module.css';

type Props = Omit<ComponentPropsWithoutRef<'input'>, 'type' | 'className'> & {
  label: string;
  /** What ticking it means, under the label. */
  hint?: ReactNode;
};

export function Checkbox({ label, hint, ...input }: Props) {
  return (
    <label className={styles.checkbox}>
      <input type="checkbox" className={styles.input} {...input} />
      <span>
        <span className={styles.label}>{label}</span>
        {hint && <span className={styles.hint}>{hint}</span>}
      </span>
    </label>
  );
}
