import { Link, type To } from 'react-router';
import { formatCount } from '../words';
import { classNames } from './classNames';
import styles from './Segmented.module.css';

type Segment = { to: To; label: string; count: number; current: boolean };

type Props = {
  /** What the segments switch between, for screen readers. */
  label: string;
  segments: Segment[];
};

/** Two or three views of the same thing, side by side in one track; each is a link. */
export function Segmented({ label, segments }: Props) {
  return (
    <nav aria-label={label} className={styles.track}>
      {segments.map((segment) => (
        <Link
          key={segment.label}
          to={segment.to}
          replace
          aria-current={segment.current ? 'page' : undefined}
          className={classNames(styles.segment, segment.current && styles.current)}
        >
          {segment.label}
          <span className={styles.count}>{formatCount(segment.count)}</span>
        </Link>
      ))}
    </nav>
  );
}
