import type { HourProgress } from '../../api/replays';
import { Card, CardTitle } from '../../design/Card';
import { StaggerRow, StaggerRows } from '../../design/motion';
import { ProgressBar } from '../../design/ProgressBar';
import { Table } from '../../design/Table';
import text from '../../design/text.module.css';
import { hourLabel } from '../../time/hour';
import { localTime } from '../../time/instant';
import { counted, formatCount } from '../../words';
import styles from './LiveReplay.module.css';

/** The hours being replayed right now, each with how far it is. */
export function HoursInProgress({ hours }: { hours: HourProgress[] }) {
  return (
    <Card flush aria-labelledby="hours-in-progress">
      <div className={styles.head}>
        <CardTitle id="hours-in-progress">Hours in progress</CardTitle>
        <span className={text.muted}>Each hour is read, replayed and retried on its own.</span>
      </div>
      <Table caption="Hours being replayed now" minWidth={640} className={styles.hoursInProgress}>
        <thead>
          <tr>
            <th scope="col" style={{ width: '18%' }}>
              Hour, Asia/Bangkok
            </th>
            <th scope="col" style={{ width: '52%' }}>
              Runs done
            </th>
            <th scope="col" style={{ width: '12%' }}>
              Attempt
            </th>
            <th scope="col" style={{ width: '18%' }}>
              Claimed, your time
            </th>
          </tr>
        </thead>
        <StaggerRows>
          {hours.map((hour) => (
            <StaggerRow key={hour.hour}>
              <th scope="row" className={text.strong}>
                {hourLabel(hour.hour)}
              </th>
              <td>
                <span className={styles.runsDone}>
                  {hour.runsTotal === undefined ? (
                    <span className={styles.striped} style={{ width: 220 }} />
                  ) : (
                    <ProgressBar
                      label={`Runs done of ${hourLabel(hour.hour)}`}
                      share={hour.runsTotal === 0 ? 0 : hour.runsDone / hour.runsTotal}
                      tone="info"
                      width={220}
                    />
                  )}
                  <span>
                    {formatCount(hour.runsDone)}{' '}
                    <span className={styles.unknown}>
                      {hour.runsTotal === undefined
                        ? '(total not counted yet)'
                        : `of ${counted(hour.runsTotal, 'run')}`}
                    </span>
                  </span>
                </span>
              </td>
              <td>{hour.attempt}</td>
              <td>{hour.claimedAt ? localTime(hour.claimedAt, { seconds: true }) : ''}</td>
            </StaggerRow>
          ))}
        </StaggerRows>
      </Table>
    </Card>
  );
}
