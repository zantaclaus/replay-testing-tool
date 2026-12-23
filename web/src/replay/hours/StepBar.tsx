import { Fill } from '../../design/motion';
import styles from './HoursTab.module.css';
import type { StepTime } from './timings';

type Props = {
  /** The bar in words, for screen readers. */
  label: string;
  steps: StepTime[];
  height: number;
};

/** One bar split by the steps of an attempt, each as wide as its share of the time. */
export function StepBar({ label, steps, height }: Props) {
  const inWords = steps
    .filter((step) => step.millis > 0)
    .map((step) => `${step.label} ${step.time}`)
    .join(', ');
  return (
    <span
      role="img"
      aria-label={`${label}: ${inWords}`}
      className={styles.stepTrack}
      style={{ height }}
    >
      <Fill share={1} className={styles.stepBar}>
        {steps
          .filter((step) => step.millis > 0)
          .map((step) => (
            <span
              key={step.key}
              data-step={step.key}
              title={`${step.label}: ${step.time}`}
              className={styles.stepPart}
              style={{ flexGrow: step.millis }}
            />
          ))}
      </Fill>
    </span>
  );
}
