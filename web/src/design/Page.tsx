import type { ReactNode } from 'react';
import { Entrance } from './motion';
import styles from './Page.module.css';

/** The column a page lays its header and cards in. It rises into place when the page opens. */
export function Page({ children }: { children: ReactNode }) {
  return <Entrance className={styles.page}>{children}</Entrance>;
}
