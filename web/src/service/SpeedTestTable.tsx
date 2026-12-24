import { Fragment } from 'react';
import { Label } from '../design/Label';
import { LiveDot } from '../design/LiveDot';
import { StaggerRow, StaggerRows } from '../design/motion';
import { Table } from '../design/Table';
import text from '../design/text.module.css';
import type { SpeedTestRow } from './speedTestRow';
import styles from './SpeedTestTable.module.css';

const NOTHING = <span className={text.muted}>-</span>;

export function SpeedTestTable({ rows }: { rows: SpeedTestRow[] }) {
  return (
    <Table caption="Speed tests, newest first" minWidth={880}>
      <thead>
        <tr>
          <th scope="col" style={{ width: '13%' }}>
            Source
          </th>
          <th scope="col" style={{ width: '15%' }}>
            Hour
          </th>
          <th scope="col" style={{ width: '14%' }}>
            Status
          </th>
          <th scope="col" style={{ width: '16%' }}>
            Read
          </th>
          <th scope="col" style={{ width: '27%' }}>
            Time
          </th>
          <th scope="col" style={{ width: '15%' }}>
            Requested
          </th>
        </tr>
      </thead>
      <StaggerRows>
        {rows.map((row) => (
          <StaggerRow key={row.id}>
            <td className={text.strong}>{row.source}</td>
            <td>
              {row.hour}
              <span className={text.second}>Asia/Bangkok</span>
            </td>
            <td>
              <span className={styles.status}>
                <Label tone={row.status.tone}>{row.status.label}</Label>
                {row.status.running && <LiveDot tone={row.status.tone} />}
              </span>
            </td>
            <td>
              {row.rows ? `${row.rows} rows` : NOTHING}
              {row.size && <span className={text.second}>{row.size}</span>}
            </td>
            <td>
              {row.failure ??
                (row.took ? `${row.took}${row.speed ? `, ${row.speed}` : ''}` : NOTHING)}
              {row.steps.length > 0 && (
                <span className={text.second}>
                  {row.steps.map((step, index) => (
                    <Fragment key={step}>
                      {index > 0 && ' · '}
                      <span className={styles.step}>{step}</span>
                    </Fragment>
                  ))}
                </span>
              )}
            </td>
            <td className={text.muted}>{row.requested}</td>
          </StaggerRow>
        ))}
      </StaggerRows>
    </Table>
  );
}
