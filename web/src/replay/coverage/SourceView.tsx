import { memo, useEffect, useRef } from 'react';
import { classNames } from '../../design/classNames';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { LINE_MARKS, type LineMark } from './coverage';
import styles from './CoverageTab.module.css';
import type { SourceLine } from './sourceLines';

const markOf = new Map<LineMark, (typeof LINE_MARKS)[number]>(
  LINE_MARKS.map((known) => [known.mark, known]),
);

type Props = {
  lines: SourceLine[];
  /** The line a link pointed at: it is marked and scrolled into view. */
  line?: number;
};

/** Drawn again only for other lines: a file can have thousands, and a search beside it draws the tab per key. */
export const SourceView = memo(function SourceView({ lines, line }: Props) {
  const pointedAt = useRef<HTMLLIElement>(null);
  useEffect(() => {
    pointedAt.current?.scrollIntoView({ block: 'center' });
  }, [line]);

  return (
    <>
      <ol aria-label="Source with coverage marks" tabIndex={0} className={styles.code}>
        {lines.map(({ number, text: code, mark }) => {
          const known = mark && markOf.get(mark);
          return (
            <li
              key={number}
              ref={number === line ? pointedAt : undefined}
              aria-current={number === line ? 'true' : undefined}
              className={classNames(
                styles.codeLine,
                known && tones[known.tone],
                known && styles.marked,
                number === line && styles.pointedAt,
              )}
            >
              <span className={styles.glyph} title={mark}>
                {known && (
                  <>
                    <span aria-hidden="true">{known.glyph}</span>
                    <span className={text.visuallyHidden}>{known.mark}</span>
                  </>
                )}
              </span>
              <span className={styles.lineNumber}>{number}</span>
              <span className={styles.lineText}>{code}</span>
            </li>
          );
        })}
      </ol>
      <div className={styles.key}>
        {LINE_MARKS.map(({ mark, glyph, tone }) => (
          <span key={mark}>
            <b className={classNames(styles.glyph, styles.keyMark, styles.marked, tones[tone])}>
              {glyph}
            </b>{' '}
            {mark}
          </span>
        ))}
        <span>no mark: nothing to run on the line</span>
      </div>
    </>
  );
});
