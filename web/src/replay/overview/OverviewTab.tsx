import type { HourProgress, ReplaySummary } from '../../api/replays';
import type { Report } from '../../api/report';
import { Notice } from '../../design/Notice';
import { HourGridCard } from '../HourGridCard';
import { CoverageCard } from './CoverageCard';
import { FailedHoursCard } from './FailedHoursCard';
import { NotAMatchChart } from './NotAMatchChart';
import styles from './OverviewTab.module.css';
import { SignOffCard } from './SignOffCard';
import { VerdictCard } from './VerdictCard';

type Props = {
  replay: ReplaySummary;
  hours: HourProgress[];
  report: Report;
};

export function OverviewTab({ replay, hours, report }: Props) {
  return (
    <>
      {report.warnings.map((warning) => (
        <Notice key={warning} tone="warn">
          Warning: {warning}.
        </Notice>
      ))}
      <VerdictCard replayId={replay.id} report={report} />
      <div className={styles.pair}>
        <SignOffCard replayId={replay.id} report={report} />
        <CoverageCard replay={replay} coverage={report.coverage} />
      </div>
      {replay.hours.failed > 0 && (
        <>
          <FailedHoursCard replayId={replay.id} hours={report.hours} />
          <HourGridCard title="Hours" replay={replay} hours={hours} />
        </>
      )}
      {report.totals.runs > 0 && <NotAMatchChart hours={report.hours} />}
    </>
  );
}
