import { Fill } from './motion';
import styles from './VerdictBar.module.css';

export type VerdictSegment = {
  /** The verdict as the API writes it: `match`, `expected mismatch`, `mismatch`, `couldn't replay`. */
  verdict: string;
  /** From 0 to 1; the shares of a bar add up to 1. */
  share: number;
};

const colourOf: Record<string, string> = {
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
};

/** One bar split by verdict. It grows from the left as it enters. */
export function VerdictBar({ label, segments, height = 8 }: Props) {
  return (
    <span role="img" aria-label={label} className={styles.track} style={{ height }}>
      <Fill share={1} className={styles.segments}>
        {segments
          .filter((segment) => segment.share > 0)
          .map((segment) => (
            <span
              key={segment.verdict}
              className={styles.segment}
              style={{ flexGrow: segment.share, background: colourOf[segment.verdict] }}
            />
          ))}
      </Fill>
    </span>
  );
}

export function VerdictDot({ verdict }: { verdict: string }) {
  return <span className={styles.dot} style={{ background: colourOf[verdict] }} />;
}
