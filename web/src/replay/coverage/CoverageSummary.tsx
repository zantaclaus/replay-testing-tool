import { Card } from '../../design/Card';
import { classNames } from '../../design/classNames';
import { Donut } from '../../design/Donut';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { counted, formatCount, shareLabel } from '../../words';
import {
  coveredShare,
  gapSentence,
  LINE_MARKS,
  lineSlices,
  lineTotal,
  type MeasuredCoverage,
} from './coverage';
import styles from './CoverageTab.module.css';

export function CoverageSummary({ coverage }: { coverage: MeasuredCoverage }) {
  const { lines, files, classes, skippedSources } = coverage;
  const total = lineTotal(lines);
  const share = shareLabel(coveredShare(lines));
  return (
    <Card aria-label="Coverage summary" className={styles.summary}>
      <Donut
        label={`${share} of lines covered`}
        slices={lineSlices(lines)}
        size={96}
        thickness={14}
      >
        <b className={styles.summaryShare}>{share}</b>
      </Donut>
      <div className={styles.summaryWords}>
        <h2 className={styles.summaryTitle}>
          {share} of {counted(total, 'line')} covered
        </h2>
        <span className={text.muted}>{gapSentence(coverage)}</span>
        {skippedSources.map(({ reason, files: skipped }) => (
          <span key={reason} className={text.second}>
            Source text not kept for {counted(skipped, 'file')}: {reason}.
          </span>
        ))}
      </div>
      <dl className={styles.stats}>
        {LINE_MARKS.map(({ key, label, tone }) => (
          <div key={key} className={styles.stat}>
            <dt className={text.second}>
              <span className={classNames(styles.dot, tones[tone])} />
              {label}
            </dt>
            <dd>{formatCount(lines[key])}</dd>
          </div>
        ))}
        <div className={styles.stat}>
          <dt className={text.second}>Files, classes</dt>
          <dd>
            {files.length}, {classes}
          </dd>
        </div>
      </dl>
    </Card>
  );
}
