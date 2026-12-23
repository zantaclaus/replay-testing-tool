import { Card } from '../design/Card';
import { Skeleton } from '../design/Skeleton';
import styles from './ReplayPage.module.css';

/** Holds the place of a replay while the first answer is on its way. */
export function ReplaySkeleton() {
  return (
    <div role="status" aria-label="Loading the replay" className={styles.skeleton}>
      <Skeleton width={420} height={20} />
      <Card>
        <Skeleton width={220} height={32} />
        <Skeleton height={12} radius={999} />
        <Skeleton width="60%" />
      </Card>
      <Card>
        <Skeleton width={160} height={20} />
        <Skeleton height={120} radius={12} />
      </Card>
    </div>
  );
}
