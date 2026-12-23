import type { ReactNode } from 'react';
import { classNames } from '../design/classNames';
import { CheckIcon } from '../design/icons';
import styles from './FormStep.module.css';

type Props = {
  number: number;
  title: string;
  lead: string;
  /** The step is complete: its number becomes a tick. */
  done: boolean;
  /** A label at the right of the title. */
  aside?: ReactNode;
  children: ReactNode;
};

/** One numbered band of the New replay form. */
export function FormStep({ number, title, lead, done, aside, children }: Props) {
  return (
    <fieldset className={styles.step}>
      <div className={styles.head}>
        <span className={classNames(styles.badge, done && styles.done)} aria-hidden="true">
          {done ? <CheckIcon /> : number}
        </span>
        <div className={styles.words}>
          <legend className={styles.title}>
            {number}. {title}
          </legend>
          <p className={styles.lead}>{lead}</p>
        </div>
        {aside}
      </div>
      <div className={styles.fields}>{children}</div>
    </fieldset>
  );
}
