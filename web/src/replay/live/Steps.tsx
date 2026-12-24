import { classNames } from '../../design/classNames';
import { CheckIcon } from '../../design/icons';
import text from '../../design/text.module.css';
import styles from './LiveReplay.module.css';
import type { Step } from './liveSteps';

export function Steps({ steps }: { steps: Step[] }) {
  return (
    <ol aria-label="Steps" className={styles.steps}>
      {steps.map((step, index) => (
        <li
          key={step.label}
          aria-current={step.state === 'current' || step.state === 'waiting' ? 'step' : undefined}
          className={classNames(styles.step, styles[step.state])}
        >
          <span className={styles.number}>{step.state === 'done' ? <CheckIcon /> : index + 1}</span>
          <span className={styles.stepWords}>
            <b className={styles.stepLabel}>{step.label}</b>
            <span className={text.second}>{step.detail}</span>
          </span>
          {index < steps.length - 1 && <span className={styles.road} aria-hidden="true" />}
        </li>
      ))}
    </ol>
  );
}
