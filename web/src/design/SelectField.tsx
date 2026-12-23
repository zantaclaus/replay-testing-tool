import type { ComponentPropsWithoutRef, ReactNode } from 'react';
import { classNames } from './classNames';
import { Field } from './Field';
import styles from './Field.module.css';
import { ChevronDownIcon } from './icons';

type Props = Omit<ComponentPropsWithoutRef<'select'>, 'id' | 'className'> & {
  id: string;
  label: string;
  hint?: ReactNode;
  invalid?: boolean;
  /** A label shown inside the box, before the chevron. */
  adornment?: ReactNode;
  className?: string;
};

export function SelectField({
  id,
  label,
  hint,
  invalid,
  adornment,
  className,
  children,
  ...select
}: Props) {
  return (
    <Field label={label} htmlFor={id} hint={hint} invalid={invalid} className={className}>
      <select
        id={id}
        className={classNames(styles.control, styles.select)}
        aria-invalid={invalid || undefined}
        aria-describedby={hint ? `${id}-hint` : undefined}
        {...select}
      >
        {children}
      </select>
      {adornment && <span className={styles.adornment}>{adornment}</span>}
      <span className={styles.chevron}>
        <ChevronDownIcon size={18} />
      </span>
    </Field>
  );
}
