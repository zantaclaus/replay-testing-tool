import type { ComponentProps, ReactNode } from 'react';
import { classNames } from './classNames';
import { Field } from './Field';
import styles from './Field.module.css';

type Props = Omit<ComponentProps<'input'>, 'id' | 'className'> & {
  id: string;
  label: string;
  hint?: ReactNode;
  invalid?: boolean;
  /** Commits, digests and ids read better in the mono face. */
  mono?: boolean;
  /** An icon before the text. */
  leading?: ReactNode;
  className?: string;
};

export function TextField({ id, label, hint, invalid, mono, leading, className, ...input }: Props) {
  return (
    <Field label={label} htmlFor={id} hint={hint} invalid={invalid} className={className}>
      {leading}
      <input
        id={id}
        className={classNames(styles.control, mono && styles.mono)}
        aria-invalid={invalid || undefined}
        aria-describedby={hint ? `${id}-hint` : undefined}
        {...input}
      />
    </Field>
  );
}
