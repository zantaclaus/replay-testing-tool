import { Link } from 'react-router';
import { Card, CardTitle } from '../design/Card';
import { ChevronRightIcon } from '../design/icons';
import { Label } from '../design/Label';
import { Table } from '../design/Table';
import text from '../design/text.module.css';
import { HOUR_ZONE, hourLabel, type Hour } from '../time/hour';
import { counted, sentenceCase } from '../words';
import styles from './FailedHoursCard.module.css';

const HOURS_SHOWN = 5;
const MAX_HEIGHT = 420;

type FailedHour = { hour: Hour; failure?: string; attempts: number };

type Props = {
  hours: FailedHour[];
  /** The path of the Hours tab. With one, the card lists the first hours and links to the rest. */
  hoursTab?: string;
};

/** The hours that failed and why, in the fixed words of the API. */
export function FailedHoursCard({ hours, hoursTab }: Props) {
  const shown = hoursTab ? hours.slice(0, HOURS_SHOWN) : hours;
  return (
    <Card flush aria-labelledby="failed-hours">
      <div className={styles.head}>
        <CardTitle id="failed-hours">Failed hours</CardTitle>
        <span className={text.muted}>{HOUR_ZONE}</span>
      </div>
      <Table
        caption="The hours that failed and why"
        tight
        maxHeight={MAX_HEIGHT}
        className={styles.table}
      >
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
          {shown.map(({ hour, failure, attempts }) => (
            <tr key={hour}>
              <th scope="row" className={text.strong}>
                {hoursTab ? (
                  <Link to={{ pathname: hoursTab, search: `?show=failed&hour=${hour}` }}>
                    {hourLabel(hour)}
                  </Link>
                ) : (
                  hourLabel(hour)
                )}
              </th>
              <td className={styles.failing}>
                {failure ? sentenceCase(failure) : 'No reason given'}
              </td>
              <td className={styles.attempts}>
                <Label tone="red">{counted(attempts, 'attempt')}</Label>
              </td>
            </tr>
          ))}
        </tbody>
      </Table>
      {hoursTab && hours.length > HOURS_SHOWN && (
        <Link to={{ pathname: hoursTab, search: '?show=failed' }} className={styles.all}>
          All {hours.length} failed hours <ChevronRightIcon size={14} />
        </Link>
      )}
    </Card>
  );
}
