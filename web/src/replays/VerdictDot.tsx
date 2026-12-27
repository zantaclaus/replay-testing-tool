import type { Verdict } from '../api/report';
import styles from './VerdictDot.module.css';
import { verdictColour } from './verdicts';

export function VerdictDot({ verdict }: { verdict: Verdict }) {
  return <span className={styles.dot} style={{ background: verdictColour(verdict) }} />;
}
