import { classNames } from './classNames';
import { Fill } from './motion';
import styles from './VerdictBar.module.css';

/** The verdicts as the API writes them. */
type Verdict = 'match' | 'expected mismatch' | 'mismatch' | "couldn't replay";

export type VerdictSegment = {
  verdict: Verdict;
  /** From 0 to 1; the shares of a bar add up to 1. */
  share: number;
};

export const verdictColour: Record<Verdict, string> = {
  match: 'var(--verdict-match)',
  'expected mismatch': 'var(--verdict-expected-mismatch)',
  mismatch: 'var(--verdict-mismatch)',
  "couldn't replay": 'var(--verdict-could-not-replay)',
};

type Props = {
  /** The bar in words, for screen readers: `78,970 Match, 96 Mismatch`. */
  label: string;
  segments: VerdictSegment[];
  height?: number;
  /** Round segments that each stay wide enough to point at, for a bar that has the room. */
  pills?: boolean;
};

/** One bar split by verdict. It grows from the left as it enters. */
export function VerdictBar({ label, segments, height = 8, pills = false }: Props) {
  return (
    <span
      role="img"
      aria-label={label}
      className={classNames(styles.track, pills && styles.pills)}
      style={{ height }}
    >
      <Fill share={1} className={styles.segments}>
        {segments
          .filter((segment) => segment.share > 0)
          .map((segment) => (
            <span
              key={segment.verdict}
              className={styles.segment}
              style={{ flexGrow: segment.share, background: verdictColour[segment.verdict] }}
            />
          ))}
      </Fill>
    </span>
  );
}

export function VerdictDot({ verdict }: { verdict: Verdict }) {
  return <span className={styles.dot} style={{ background: verdictColour[verdict] }} />;
}
