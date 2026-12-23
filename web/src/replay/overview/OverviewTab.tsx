import type { ReplaySummary } from '../../api/replays';
import type { Report } from '../../api/report';
import { Notice } from '../../design/Notice';
import { CoverageCard } from './CoverageCard';
import { NotAMatchChart } from './NotAMatchChart';
import styles from './OverviewTab.module.css';
import { SignOffCard } from './SignOffCard';
import { VerdictCard } from './VerdictCard';

type Props = {
  replay: ReplaySummary;
  report: Report;
};

export function OverviewTab({ replay, report }: Props) {
  return (
    <>
      {report.warnings.map((warning) => (
        <Notice key={warning} tone="neutral">
          Warning: {warning}.
        </Notice>
      ))}
      <VerdictCard replayId={replay.id} report={report} />
      <div className={styles.pair}>
        <SignOffCard replayId={replay.id} report={report} />
        <CoverageCard replay={replay} coverage={report.coverage} />
      </div>
      {report.totals.runs > 0 && <NotAMatchChart hours={report.hours} />}
    </>
  );
}
