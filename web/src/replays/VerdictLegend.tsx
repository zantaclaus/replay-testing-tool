import { VerdictDot } from '../design/VerdictBar';
import { VERDICTS, verdictLabel } from './verdicts';
import styles from './VerdictLegend.module.css';

/** The colour of each verdict, for whoever reads a verdict bar. */
export function VerdictLegend() {
  return (
    <span className={styles.legend}>
      {VERDICTS.map((verdict) => (
        <span key={verdict}>
          <VerdictDot verdict={verdict} />
          {verdictLabel(verdict)}
        </span>
      ))}
    </span>
  );
}
