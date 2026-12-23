import type { ReactNode } from 'react';
import styles from './Donut.module.css';
import { Arc } from './motion';

export type DonutSlice = {
  /** A CSS colour. */
  colour: string;
  /** From 0 to 1; the slices of a ring add up to 1. */
  share: number;
};

type Props = {
  /** The ring in words, for screen readers. */
  label: string;
  slices: DonutSlice[];
  size: number;
  thickness: number;
  /** What stands in the middle of the ring. */
  children?: ReactNode;
};

/** A ring split into slices, drawn clockwise from the top. */
export function Donut({ label, slices, size, thickness, children }: Props) {
  const radius = (size - thickness) / 2;
  const starts = slices.map((_, index) =>
    slices.slice(0, index).reduce((sum, slice) => sum + slice.share, 0),
  );
  return (
    <span role="img" aria-label={label} className={styles.donut} style={{ width: size }}>
      <svg width={size} height={size} viewBox={`${-size / 2} ${-size / 2} ${size} ${size}`}>
        <g transform="rotate(-90)">
          <circle r={radius} fill="none" className={styles.track} strokeWidth={thickness} />
          {slices.map((slice, index) => (
            <Arc
              key={slice.colour}
              radius={radius}
              from={starts[index] ?? 0}
              share={slice.share}
              stroke={slice.colour}
              strokeWidth={thickness}
            />
          ))}
        </g>
      </svg>
      {children && <span className={styles.middle}>{children}</span>}
    </span>
  );
}
