import type { CoverageFile } from '../../api/report';
import text from '../../design/text.module.css';
import { gapLabel } from './coverage';
import styles from './CoverageTab.module.css';
import { GapKind } from './GapKind';

type Gap = CoverageFile['gaps'][number];

function meaningOf({ kind, lines }: Gap): string {
  if (kind === 'partly covered') return 'Some branches here never ran.';
  const count = lines.last - lines.first + 1;
  return count === 1 ? 'This line never ran.' : `${count} lines in a row never ran.`;
}

/** The gaps of a file as plain lines, for a file whose text cannot be shown. */
export function GapList({ gaps }: { gaps: Gap[] }) {
  return (
    <ul className={styles.gapList}>
      {gaps.map((gap) => (
        <li key={gap.lines.first} className={styles.gapItem}>
          <span className={styles.gapLines}>{gapLabel(gap.lines)}</span>
          <span>
            <GapKind kind={gap.kind} />
            <span className={text.second}>{meaningOf(gap)}</span>
          </span>
        </li>
      ))}
    </ul>
  );
}
