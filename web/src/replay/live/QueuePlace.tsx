import text from '../../design/text.module.css';
import { classNames } from '../../design/classNames';
import { counted } from '../../words';
import styles from './LiveReplay.module.css';

const SHOWN_AHEAD = 4;

type Props = {
  /** 1 is next in line; nothing when the tool did not say. */
  position?: number;
};

function placeInWords(position: number | undefined): string {
  if (position === undefined) return 'Its hours start as soon as a worker is free.';
  if (position === 1) return 'Next in line: its hours start as soon as a worker is free.';
  const ahead = position - 1;
  return `Position ${position} in the queue: ${counted(ahead, 'replay')} ${ahead === 1 ? 'is' : 'are'} ahead of this one.`;
}

/** Where a queued replay stands in the line for a worker. */
export function QueuePlace({ position }: Props) {
  const ahead = position === undefined ? 0 : position - 1;
  return (
    <div className={styles.queue}>
      <div>
        <h2 className={styles.queueTitle}>Waiting for a free worker</h2>
        <span className={text.muted}>{placeInWords(position)}</span>
      </div>
      {position !== undefined && (
        <ol aria-label="Queue" className={styles.line}>
          {ahead > SHOWN_AHEAD && <li className={text.muted}>{ahead - SHOWN_AHEAD} more</li>}
          {Array.from({ length: Math.min(ahead, SHOWN_AHEAD) }, (_, index) => (
            <li key={index} className={styles.place}>
              Replay ahead
            </li>
          ))}
          <li className={classNames(styles.place, styles.mine)}>This replay</li>
        </ol>
      )}
    </div>
  );
}
