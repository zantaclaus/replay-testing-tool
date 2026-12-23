import type { AttemptTimings } from '../../api/replays';
import { Card, CardTitle } from '../../design/Card';
import { Skeleton } from '../../design/Skeleton';
import text from '../../design/text.module.css';
import { counted } from '../../words';
import styles from './HoursTab.module.css';
import { StepBar } from './StepBar';
import { timeByStep } from './timings';

type Props = {
  /** Every attempt of every hour; nothing while the timings are loading. */
  attempts?: AttemptTimings[];
};

/** Where the time of the whole replay went, step by step, over every attempt of every hour. */
export function TimeCard({ attempts }: Props) {
  const steps = attempts && timeByStep(attempts);
  return (
    <Card aria-labelledby="time">
      <div className={styles.cardHead}>
        <CardTitle id="time">Where the time went</CardTitle>
        {attempts && (
          <span className={text.muted}>
            Added up over the {counted(attempts.length, 'attempt')} of every hour.
          </span>
        )}
      </div>
      {steps ? (
        <>
          <StepBar label="Time of all attempts by step" steps={steps} height={12} />
          <ul className={styles.stepKey}>
            {steps.map((step) => (
              <li key={step.key} title={`${step.label}: ${step.means}`}>
                <span className={styles.swatch} data-step={step.key} />
                {step.label} <b>{step.percent}</b>
                <span className={text.muted}>{step.time}</span>
              </li>
            ))}
          </ul>
        </>
      ) : (
        <Skeleton height={12} radius={999} />
      )}
    </Card>
  );
}
