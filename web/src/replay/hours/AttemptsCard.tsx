import type { AttemptTimings } from '../../api/replays';
import { Card, CardTitle } from '../../design/Card';
import { Label } from '../../design/Label';
import { StaggerItem, StaggerList } from '../../design/motion';
import { Skeleton } from '../../design/Skeleton';
import text from '../../design/text.module.css';
import { hourLabel, type Hour } from '../../time/hour';
import styles from './HoursTab.module.css';
import { StepBar } from './StepBar';
import { attemptRow } from './timings';

type Props = {
  hour: Hour;
  /** Nothing while the timings are loading, or when the hour was never claimed. */
  attempts?: AttemptTimings[];
  loading: boolean;
};

/** Every attempt at one hour: which instance tried, how it ended, and where its time went. */
export function AttemptsCard({ hour, attempts = [], loading }: Props) {
  return (
    <Card aria-labelledby="attempts">
      <div className={styles.cardHead}>
        <CardTitle id="attempts">Attempts at {hourLabel(hour)}</CardTitle>
        <span className={text.muted}>Pick an hour in the table to see its attempts.</span>
      </div>
      {loading && <Skeleton height={48} radius={8} />}
      {!loading && attempts.length === 0 && (
        <span className={text.muted}>No instance claimed this hour.</span>
      )}
      <StaggerList key={hour} role="list" className={styles.attempts}>
        {attempts
          .map((attempt) => attemptRow(attempt))
          .map((attempt) => (
            <StaggerItem key={attempt.number} role="listitem" className={styles.attempt}>
              <div className={styles.attemptHead}>
                <b>Attempt {attempt.number}</b>
                <Label tone={attempt.tone}>{attempt.ending}</Label>
                <span className={text.muted}>
                  {attempt.window}, your time, on instance{' '}
                  <span className={text.mono}>{attempt.instance}</span>
                </span>
              </div>
              <StepBar
                label={`Time of attempt ${attempt.number} by step`}
                steps={attempt.steps}
                height={8}
              />
              <dl className={styles.stepTimes}>
                {attempt.steps.map((step) => (
                  <div key={step.key} title={step.means}>
                    <dt>
                      <span className={styles.swatch} data-step={step.key} />
                      {step.label}
                    </dt>
                    <dd>{step.reached ? step.time : 'Not reached'}</dd>
                  </div>
                ))}
              </dl>
            </StaggerItem>
          ))}
      </StaggerList>
    </Card>
  );
}
