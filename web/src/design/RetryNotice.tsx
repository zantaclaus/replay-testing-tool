import type { ReactNode } from 'react';
import { Button } from './Button';
import { Notice } from './Notice';
import styles from './RetryNotice.module.css';

type Props = {
  /** Left out when asking again would get the same answer. */
  onRetry?: () => void;
  children: ReactNode;
};

/** Says why something could not be loaded and offers to ask for it again. */
export function RetryNotice({ onRetry, children }: Props) {
  return (
    <div className={styles.retry}>
      <Notice tone="bad">{children}</Notice>
      {onRetry && (
        <Button variant="outline" size="small" onClick={onRetry}>
          Try again
        </Button>
      )}
    </div>
  );
}
