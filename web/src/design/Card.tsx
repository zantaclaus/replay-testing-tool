import type { ComponentPropsWithoutRef } from 'react';
import { classNames } from './classNames';
import styles from './Card.module.css';

type Props = ComponentPropsWithoutRef<'section'> & {
  /** No padding and no gap: the content draws its own bands, as a table with a toolbar does. */
  flush?: boolean;
};

export function Card({ flush = false, className, ...section }: Props) {
  return (
    <section className={classNames(styles.card, flush && styles.flush, className)} {...section} />
  );
}

export function CardTitle(heading: ComponentPropsWithoutRef<'h2'>) {
  return <h2 className={styles.title} {...heading} />;
}
