import { StaggerRows } from '../design/motion';
import { Skeleton } from '../design/Skeleton';
import { Table } from '../design/Table';
import text from '../design/text.module.css';
import type { ReplayRow } from './replayRow';
import styles from './ReplaysTable.module.css';
import { ReplayTableRow } from './ReplayTableRow';

type Props = {
  /** Nothing while the list is loading. */
  rows?: ReplayRow[];
  pageSize: number;
  /** The reader chose Stop for a replay; nothing has been stopped yet. */
  onStop: (id: string) => void;
};

export function ReplaysTable({ rows, pageSize, onStop }: Props) {
  return (
    <Table
      caption="The latest replays, newest first"
      minWidth={960}
      className={styles.table}
      aria-busy={!rows}
    >
      <thead>
        <tr>
          <th scope="col" style={{ width: '27%' }}>
            Replay
          </th>
          <th scope="col" style={{ width: '20%' }}>
            Hours
          </th>
          <th scope="col" style={{ width: '14%' }}>
            Status
          </th>
          <th scope="col" style={{ width: '18%' }}>
            Result
          </th>
          <th scope="col" style={{ width: '17%' }}>
            Started, your time
          </th>
          <th scope="col" className={styles.actions}>
            <span className={text.visuallyHidden}>Actions</span>
          </th>
        </tr>
      </thead>
      {rows ? (
        <StaggerRows>
          {rows.map((row) => (
            <ReplayTableRow key={row.id} row={row} onStop={onStop} />
          ))}
          {rows.length === 0 && (
            <tr>
              <td colSpan={6} className={styles.empty}>
                No replay matches these filters.
              </td>
            </tr>
          )}
        </StaggerRows>
      ) : (
        <tbody>
          {Array.from({ length: Math.min(pageSize, 5) }, (_, index) => (
            <tr key={index}>
              <td>
                <span className={styles.replay}>
                  <Skeleton width={44} height={44} radius={12} />
                  <Skeleton width={160} />
                </span>
              </td>
              <td>
                <Skeleton width={150} />
              </td>
              <td>
                <Skeleton width={64} height={24} />
              </td>
              <td>
                <Skeleton width={96} />
              </td>
              <td>
                <Skeleton width={88} />
              </td>
              <td />
            </tr>
          ))}
        </tbody>
      )}
    </Table>
  );
}
