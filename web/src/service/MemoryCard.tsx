import type { ServiceReadiness } from '../api/service';
import { Card, CardTitle } from '../design/Card';
import { CountUp } from '../design/motion';
import { ProgressBar } from '../design/ProgressBar';
import { Skeleton } from '../design/Skeleton';
import text from '../design/text.module.css';
import { formatCount } from '../words';
import styles from './MemoryCard.module.css';

type Props = {
  /** Nothing until the first answer. */
  memory?: ServiceReadiness['memory'];
};

const MEBIBYTE = 1024 * 1024;

/** `512 MiB`: the unit the heap is set in. */
const mebibytes = (count: number) => `${formatCount(count)} MiB`;

/**
 * The memory of the tool instance that answered. With several instances behind one address,
 * each check may be answered by another one.
 */
export function MemoryCard({ memory }: Props) {
  return (
    <Card aria-labelledby="memory">
      <div className={styles.head}>
        <CardTitle id="memory">Memory</CardTitle>
        <span className={text.muted}>Of the instance that answered, not its replay JVM</span>
      </div>
      {memory ? (
        <>
          <ProgressBar
            label="Heap used"
            share={memory.heapMaxBytes > 0 ? memory.heapUsedBytes / memory.heapMaxBytes : 0}
            tone="info"
          />
          <div className={styles.figures}>
            <span>
              <b className={text.strong}>
                <CountUp value={Math.round(memory.heapUsedBytes / MEBIBYTE)} format={mebibytes} />
              </b>{' '}
              of {mebibytes(Math.round(memory.heapMaxBytes / MEBIBYTE))} heap used
            </span>
            <span className={text.muted}>
              <CountUp value={Math.round(memory.nonHeapUsedBytes / MEBIBYTE)} format={mebibytes} />{' '}
              non-heap
            </span>
          </div>
        </>
      ) : (
        <Skeleton height={36} />
      )}
    </Card>
  );
}
