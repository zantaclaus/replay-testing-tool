import { classNames } from '../../design/classNames';
import { CountUp } from '../../design/motion';
import { ProgressBar } from '../../design/ProgressBar';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { VerdictDot } from '../../replays/VerdictDot';
import { verdictTone } from '../../replays/verdicts';
import { counted, shareLabel } from '../../words';
import styles from './LiveReplay.module.css';
import type { Progress } from './progress';

/** The three counts of a running replay: hours ended, runs done, verdicts so far. */
export function ProgressCounts({ progress }: { progress: Progress }) {
  const { hours, runs, verdicts, hoursFinished } = progress;
  return (
    <div className={styles.counts}>
      <div className={styles.count}>
        <span className={styles.overline}>HOURS ENDED</span>
        <span className={styles.big}>
          <CountUp value={hours.ended} /> <span className={styles.of}>/ {hours.total}</span>
        </span>
        <ProgressBar label="Hours ended" share={hours.share} tone="info" />
        <span className={text.second}>{hours.standing || 'Every hour has ended'}</span>
      </div>
      <div className={styles.count}>
        <span className={styles.overline}>RUNS DONE</span>
        <span className={styles.big}>
          <CountUp value={runs.done} />
        </span>
        {runs.total === undefined ? (
          <>
            <span className={styles.striped} />
            <span className={text.second}>
              The total is known once every hour has counted its runs: {runs.hoursCounted} of{' '}
              {hours.total} have.
            </span>
          </>
        ) : (
          <>
            <ProgressBar
              label="Runs done"
              share={runs.total === 0 ? 0 : runs.done / runs.total}
              tone="info"
            />
            <span className={text.second}>of {counted(runs.total, 'run')}</span>
          </>
        )}
      </div>
      <div className={styles.count}>
        <span className={styles.overline}>VERDICTS SO FAR</span>
        <dl className={styles.verdicts}>
          {verdicts.map(({ verdict, label, runs: count, share }) => (
            <div key={verdict} className={styles.verdictRow}>
              <dt className={classNames(styles.verdict, tones[verdictTone(verdict)])}>
                <VerdictDot verdict={verdict} />
                {label}
              </dt>
              <dd className={styles.runs}>
                <b>
                  <CountUp value={count} />
                </b>
              </dd>
              <dd className={styles.share}>{shareLabel(share)}</dd>
            </div>
          ))}
        </dl>
        <span className={text.second}>
          From the {counted(hoursFinished, 'finished hour')}, so these lag the runs done.
        </span>
      </div>
    </div>
  );
}
