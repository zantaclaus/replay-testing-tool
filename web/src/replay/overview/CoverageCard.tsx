import { Link } from 'react-router';
import type { ReplaySummary } from '../../api/replays';
import type { Coverage } from '../../api/report';
import { paths } from '../../app/paths';
import { Card, CardTitle } from '../../design/Card';
import { classNames } from '../../design/classNames';
import { Donut } from '../../design/Donut';
import { ChevronRightIcon } from '../../design/icons';
import { Label } from '../../design/Label';
import { ProgressBar } from '../../design/ProgressBar';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { counted, formatCount, shareLabel } from '../../words';
import { CoverageMissing } from '../coverage/CoverageMissing';
import {
  coveredShare,
  fileRows,
  LINE_MARKS,
  lineSlices,
  lineTotal,
  type MeasuredCoverage,
} from '../coverage/coverage';
import styles from './OverviewTab.module.css';

const FILES_SHOWN = 4;

type Props = {
  replay: ReplaySummary;
  coverage: Coverage;
};

/** How much of the handler's code the replay ran, and the files with the most left to run. */
export function CoverageCard({ replay, coverage }: Props) {
  return (
    <Card aria-labelledby="coverage">
      <div className={styles.cardHead}>
        <CardTitle id="coverage">Coverage</CardTitle>
        {coverage.status !== 'measured' && (
          <Label tone="warn">{coverage.status === 'off' ? 'Off' : 'Not measured'}</Label>
        )}
      </div>
      {coverage.status === 'measured' ? (
        <Measured replayId={replay.id} coverage={coverage} />
      ) : (
        <CoverageMissing replay={replay} status={coverage.status} />
      )}
    </Card>
  );
}

function Measured({ replayId, coverage }: { replayId: string; coverage: MeasuredCoverage }) {
  const { lines } = coverage;
  const total = lineTotal(lines);
  const withGap = fileRows(coverage.files).filter((file) => file.gapLines > 0);
  const mostGaps = withGap[0]?.gapLines ?? 0;
  const coverageTab = paths.replay(replayId, 'coverage');
  return (
    <>
      <div className={styles.ring}>
        <Donut
          label={`${shareLabel(coveredShare(lines))} of ${counted(total, 'line')} covered, ${lines.partlyCovered} partly covered, ${lines.missed} missed`}
          slices={lineSlices(lines)}
          size={180}
          thickness={22}
        >
          <b className={styles.percent}>{shareLabel(coveredShare(lines))}</b>
          <span className={text.second}>covered</span>
        </Donut>
      </div>
      <ul className={styles.marks}>
        {LINE_MARKS.map(({ key, label, tone }) => (
          <li key={key}>
            <span className={classNames(styles.dot, tones[tone])} />
            {label} {formatCount(lines[key])}
          </li>
        ))}
      </ul>
      {withGap.length > 0 && (
        <>
          <div className={styles.gapFiles}>
            <div className={styles.gapHead}>
              <span>Files with the most gaps</span>
              <span>Gap lines</span>
            </div>
            {withGap.slice(0, FILES_SHOWN).map((file) => (
              <Link
                key={file.path}
                to={{
                  pathname: coverageTab,
                  search: new URLSearchParams({ file: file.path }).toString(),
                }}
                className={styles.gapFile}
              >
                <span className={classNames(text.mono, text.ellipsis)}>{file.name}</span>
                <ProgressBar
                  label={`Gap lines of ${file.name}`}
                  share={file.gapLines / mostGaps}
                  tone="red"
                />
                <b className={styles.gapCount}>{file.gapLines}</b>
              </Link>
            ))}
          </div>
          <Link to={coverageTab} className={styles.more}>
            All {counted(withGap.length, 'file')} with a gap
            <ChevronRightIcon size={14} />
          </Link>
        </>
      )}
      {withGap.length === 0 && <span className={styles.why}>Every measured line was covered.</span>}
    </>
  );
}
