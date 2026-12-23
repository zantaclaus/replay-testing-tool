import type { ServiceReadiness } from '../api/service';
import { Card, CardTitle } from '../design/Card';
import { CountUp } from '../design/motion';
import { ProgressBar } from '../design/ProgressBar';
import { Skeleton } from '../design/Skeleton';
import text from '../design/text.module.css';
import styles from './QueueCard.module.css';

type Props = {
  /** Nothing until the first answer. */
  queue?: ServiceReadiness['queue'];
};

const COUNTS = [
  { key: 'workers', name: 'Workers', means: 'Hours that can be replayed at once' },
  { key: 'busy', name: 'Busy', means: 'Hours being replayed now' },
  { key: 'waiting', name: 'Waiting', means: 'Hours queued for a worker' },
] as const;

export function QueueCard({ queue }: Props) {
  return (
    <Card aria-labelledby="queue">
      <CardTitle id="queue">Queue</CardTitle>
      <dl className={styles.counts}>
        {COUNTS.map(({ key, name, means }) => (
          <div key={key} className={styles.count}>
            <dt className={styles.name}>{name.toUpperCase()}</dt>
            <dd className={styles.number}>
              {queue ? <CountUp value={queue[key]} /> : <Skeleton width={48} height={36} />}
            </dd>
            <dd className={text.second}>{means}</dd>
          </div>
        ))}
      </dl>
      {queue && (
        <div className={styles.load}>
          <ProgressBar
            label="Workers busy"
            share={queue.workers === 0 ? 0 : queue.busy / queue.workers}
            tone="info"
          />
          <span className={text.second}>
            {queue.busy} of {queue.workers} workers busy
          </span>
        </div>
      )}
    </Card>
  );
}
