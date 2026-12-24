import { Link } from 'react-router';
import type { ReportHour } from '../../api/report';
import { paths } from '../../app/paths';
import { Card, CardTitle } from '../../design/Card';
import { ChevronRightIcon } from '../../design/icons';
import { Label } from '../../design/Label';
import { Table } from '../../design/Table';
import text from '../../design/text.module.css';
import { HOUR_ZONE, hourLabel } from '../../time/hour';
import { counted, sentenceCase } from '../../words';
import styles from './OverviewTab.module.css';

const HOURS_SHOWN = 5;

type Props = {
  replayId: string;
  hours: ReportHour[];
};

/** The first hours that failed and why, in the fixed words of the API; the Hours tab has them all. */
export function FailedHoursCard({ replayId, hours }: Props) {
  const failed = hours.filter((hour) => hour.status === 'failed');
  const hoursTab = paths.replay(replayId, 'hours');
  return (
    <Card flush aria-labelledby="failed-hours">
      <div className={styles.failedHead}>
        <CardTitle id="failed-hours">Failed hours</CardTitle>
        <span className={text.muted}>{HOUR_ZONE}</span>
      </div>
      <Table caption="The hours that failed and why" tight className={styles.failedTable}>
        <thead>
          <tr>
            <th scope="col" style={{ width: '24%' }}>
              Hour
            </th>
            <th scope="col">Reason</th>
            <th scope="col" className={styles.attempts} style={{ width: '20%' }}>
              Attempts
            </th>
          </tr>
        </thead>
        <tbody>
          {failed.slice(0, HOURS_SHOWN).map((hour) => (
            <tr key={hour.hour}>
              <th scope="row">
                <Link
                  to={{ pathname: hoursTab, search: `?show=failed&hour=${hour.hour}` }}
                  className={text.strong}
                >
                  {hourLabel(hour.hour)}
                </Link>
              </th>
              <td className={styles.failing}>
                {hour.failure ? sentenceCase(hour.failure) : 'No reason given'}
              </td>
              <td className={styles.attempts}>
                <Label tone="red">{counted(hour.attempts, 'attempt')}</Label>
              </td>
            </tr>
          ))}
        </tbody>
      </Table>
      {failed.length > HOURS_SHOWN && (
        <Link to={{ pathname: hoursTab, search: '?show=failed' }} className={styles.allFailed}>
          All {failed.length} failed hours <ChevronRightIcon size={14} />
        </Link>
      )}
    </Card>
  );
}
