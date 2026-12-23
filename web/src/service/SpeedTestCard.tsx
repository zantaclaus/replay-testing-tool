import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { errorMessage } from '../api/errorMessage';
import { speedTestsQuery } from '../api/queries';
import { startSpeedTest } from '../api/speedTests';
import { Card, CardTitle } from '../design/Card';
import { Notice } from '../design/Notice';
import { Skeleton } from '../design/Skeleton';
import text from '../design/text.module.css';
import { useNow } from '../time/useNow';
import styles from './SpeedTestCard.module.css';
import { SpeedTestForm } from './SpeedTestForm';
import { speedTestRow } from './speedTestRow';
import { SpeedTestTable } from './SpeedTestTable';

export function SpeedTestCard() {
  const { data, error } = useQuery(speedTestsQuery);
  const now = useNow();
  const queryClient = useQueryClient();
  const start = useMutation({
    mutationFn: startSpeedTest,
    onSettled: () => queryClient.invalidateQueries({ queryKey: speedTestsQuery.queryKey }),
  });

  return (
    <Card flush aria-labelledby="speed-test">
      <div className={styles.head}>
        <CardTitle id="speed-test">Speed test</CardTitle>
        <p className={text.muted}>
          Reads one hour of runs from the warehouse or from S3 and drops the rows: it counts rows
          and bytes and times each step. Nothing is written. One test runs at a time.
        </p>
        <SpeedTestForm onStart={start.mutate} starting={start.isPending} />
        {start.error && <Notice tone="bad">{errorMessage(start.error)}</Notice>}
        {error && <Notice tone="bad">{errorMessage(error)}</Notice>}
      </div>
      {data ? (
        data.speedTests.length > 0 ? (
          <SpeedTestTable rows={data.speedTests.map((test) => speedTestRow(test, now))} />
        ) : (
          <p className={styles.empty}>No speed test has run yet.</p>
        )
      ) : (
        !error && (
          <div className={styles.loading} aria-busy="true" aria-label="Loading the speed tests">
            <Skeleton height={20} />
            <Skeleton height={20} />
          </div>
        )
      )}
    </Card>
  );
}
