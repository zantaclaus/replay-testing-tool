import type { HourProgress, ReplaySummary } from '../../api/replays';
import type { Report } from '../../api/report';
import { paths } from '../../app/paths';
import { Notice } from '../../design/Notice';
import { FailedHoursCard } from '../FailedHoursCard';
import { HourGridCard } from '../HourGridCard';
import { CoverageCard } from './CoverageCard';
import { NotAMatchChart } from './NotAMatchChart';
import styles from './OverviewTab.module.css';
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
        {report.totals.runs > 0 && <NotAMatchChart hours={report.hours} />}
        <CoverageCard replay={replay} coverage={report.coverage} />
      </div>
      {replay.hours.failed > 0 && (
        <>
          <FailedHoursCard
            hours={report.hours.filter(({ status }) => status === 'failed')}
            hoursTab={paths.replay(replay.id, 'hours')}
          />
          <HourGridCard title="Hours" replay={replay} hours={hours} />
        </>
      )}
    </>
  );
}
