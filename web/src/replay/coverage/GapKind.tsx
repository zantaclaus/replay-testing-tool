import { Label } from '../../design/Label';
import { LINE_MARKS } from './coverage';
import styles from './CoverageTab.module.css';

type Kind = 'missed' | 'partly covered';

const glyphOf = (kind: Kind) => LINE_MARKS.find(({ mark }) => mark === kind)?.glyph;

/** The kind of a gap with the mark the source view draws beside such a line. */
export function GapKind({ kind }: { kind: Kind }) {
  return (
    <Label tone={kind === 'missed' ? 'red' : 'warn'} size="small">
      <span aria-hidden="true" className={styles.kindGlyph}>
        {glyphOf(kind)}
      </span>
      {kind}
    </Label>
  );
}
