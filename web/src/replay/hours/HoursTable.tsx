import { Link, useSearchParams } from 'react-router';
import type { ReportHour } from '../../api/report';
import { Card, CardTitle } from '../../design/Card';
import { classNames } from '../../design/classNames';
import { FilterChips } from '../../design/FilterChips';
import { Label } from '../../design/Label';
import { StaggerRow, StaggerRows } from '../../design/motion';
import { Table } from '../../design/Table';
import text from '../../design/text.module.css';
import { HOUR_ZONE, type Hour } from '../../time/hour';
import { withUrlState } from '../../url/useUrlState';
import { sentenceCase } from '../../words';
import { hourState } from '../hourStatus';
import {
  filterHours,
  hourChips,
  hourRow,
  hoursSum,
  type HourFilter,
  type HourRow,
} from './hourRows';
import styles from './HoursTab.module.css';

type Props = {
  hours: ReportHour[];
  show: HourFilter;
  /** The hour whose attempts are shown under the table. */
  chosen?: Hour;
  onShow: (show: HourFilter) => void;
};

export function HoursTable({ hours, show, chosen, onShow }: Props) {
  const [search] = useSearchParams();
  const sum = hoursSum(hours);
  const shown = filterHours(hours, show);
  return (
    <Card flush aria-labelledby="every-hour">
      <div className={styles.tableHead}>
        <CardTitle id="every-hour">Every hour</CardTitle>
        <FilterChips
          label="Filter hours"
          chips={hourChips(hours)}
          chosen={show}
          onChoose={onShow}
        />
      </div>
      <div className={styles.scroll}>
        <Table caption="Every hour of the replay" tight minWidth={900} className={styles.table}>
          <thead>
            <tr>
              <th scope="col" style={{ width: '16%' }}>
                Hour, {HOUR_ZONE}
              </th>
              <th scope="col" style={{ width: '17%' }}>
                Status
              </th>
              <th scope="col" className={styles.number} style={{ width: '11%' }}>
                Runs
              </th>
              <th scope="col" className={styles.number} style={{ width: '14%' }}>
                Not a Match
              </th>
              <th scope="col" className={styles.number} style={{ width: '13%' }}>
                Replay time
              </th>
              <th scope="col" className={styles.number} style={{ width: '10%' }}>
                Attempts
              </th>
              <th scope="col" style={{ width: '19%' }}>
                Started to finished, your time
              </th>
            </tr>
          </thead>
          <StaggerRows key={show}>
            {shown.map((hour) => {
              const row = hourRow(hour);
              const state = hourState(hour.status);
              return (
                <StaggerRow
                  key={hour.hour}
                  className={hour.hour === chosen ? styles.chosen : undefined}
                >
                  <th scope="row">
                    <Link
                      to={{
                        search: withUrlState(search, { hour: '' }, { hour: hour.hour }).toString(),
                      }}
                      replace
                      aria-current={hour.hour === chosen ? 'true' : undefined}
                      className={text.strong}
                    >
                      {row.name}
                    </Link>
                  </th>
                  <td>
                    <Label tone={state.tone}>{state.label}</Label>
                    {hour.failure && (
                      <span className={text.second}>{sentenceCase(hour.failure)}</span>
                    )}
                  </td>
                  <Counts row={row} />
                </StaggerRow>
              );
            })}
            {shown.length === 0 && (
              <tr>
                <td colSpan={7} className={styles.empty}>
                  No hour matches this filter.
                </td>
              </tr>
            )}
          </StaggerRows>
          <tfoot>
            <tr>
              <th scope="row">{sum.name}</th>
              <td>
                <b>{sentenceCase(sum.standing)}</b>
              </td>
              <Counts row={sum} />
            </tr>
          </tfoot>
        </Table>
      </div>
      <div className={styles.foot}>
        Replay time adds up every hour, so it is longer than the replay took when hours ran side by
        side.
      </div>
    </Card>
  );
}

function Counts({ row }: { row: HourRow }) {
  return (
    <>
      <td className={styles.number}>{row.runs.toLocaleString('en-US')}</td>
      <td className={styles.number}>
        {row.notAMatch.toLocaleString('en-US')}
        <span className={classNames(text.second, row.mismatch > 0 && styles.mismatch)}>
          {row.mismatch === 0 ? 'No Mismatch' : `${row.mismatch.toLocaleString('en-US')} Mismatch`}
        </span>
      </td>
      <td className={styles.number}>{row.replayTime}</td>
      <td className={styles.number}>{row.attempts}</td>
      <td>{row.window}</td>
    </>
  );
}
