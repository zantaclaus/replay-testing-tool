import type { ComponentProps } from 'react';
import styles from './IconButton.module.css';

/** A round button that shows only an icon, so it must be given an `aria-label`. */
export function IconButton({
  type = 'button',
  ...button
}: ComponentProps<'button'> & { 'aria-label': string }) {
  return <button type={type} className={styles.button} {...button} />;
}
