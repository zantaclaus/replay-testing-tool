import { classNames } from './classNames';
import { Fill } from './motion';
import styles from './SegmentBar.module.css';

export type BarSegment = {
  key: string;
  /** A CSS colour. */
  colour: string;
  /** From 0 to 1; the shares of a bar add up to 1. */
  share: number;
};

type Props = {
  /** The bar in words, for screen readers: `78,970 Match, 96 Mismatch`. */
  label: string;
  segments: BarSegment[];
  height?: number;
  /** Round segments that each stay wide enough to point at, for a bar that has the room. */
  pills?: boolean;
};

/** One bar split into coloured shares. It grows from the left as it enters. */
export function SegmentBar({ label, segments, height = 8, pills = false }: Props) {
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
              key={segment.key}
              className={styles.segment}
              style={{ flexGrow: segment.share, background: segment.colour }}
            />
          ))}
      </Fill>
    </span>
  );
}
