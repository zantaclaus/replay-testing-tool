import type { HourProgress, ReplaySummary } from '../api/replays';
import { Card, CardTitle } from '../design/Card';
import { classNames } from '../design/classNames';
import text from '../design/text.module.css';
import { hourRangeLabel, HOUR_ZONE } from '../time/hour';
import { counted } from '../words';
import { hourGrid } from './hourGrid';
import styles from './HourGridCard.module.css';
import { HOUR_STATUSES, hourCountsLabel, hourState } from './hourStatus';

const TICKS = [0, 6, 12, 18];

type Props = {
  title: string;
  replay: ReplaySummary;
  hours: HourProgress[];
};

/** Every hour of a replay as a square, a row per Asia/Bangkok day, coloured by how it stands. */
export function HourGridCard({ title, replay, hours }: Props) {
  const counts = replay.hours;
  return (
    <Card aria-labelledby="hour-grid">
      <div className={styles.head}>
        <CardTitle id="hour-grid">{title}</CardTitle>
        <span className={text.muted}>
          {hourRangeLabel(replay.from, replay.to)}, {HOUR_ZONE}. Point at an hour for details.
        </span>
      </div>
      <div
        role="img"
        aria-label={`${counted(counts.total, 'hour')}: ${hourCountsLabel(counts)}`}
        className={styles.grid}
      >
        <div className={classNames(styles.row, styles.ticks)}>
          <span />
          {Array.from({ length: 24 }, (_, hour) => (
            <span key={hour}>{TICKS.includes(hour) ? String(hour).padStart(2, '0') : ''}</span>
          ))}
        </div>
        {hourGrid(hours).map(({ day, cells }) => (
          <div key={day} className={styles.row}>
            <span className={styles.day}>{day}</span>
            {cells.map((cell, index) =>
              cell ? (
                <span
                  key={cell.hour}
                  title={cell.title}
                  className={classNames(styles.cell, styles[cell.status])}
                >
                  {cell.share !== undefined && (
                    <span className={styles.done} style={{ width: `${cell.share * 100}%` }} />
                  )}
                  {cell.attempts && <span className={styles.attempts}>{cell.attempts}</span>}
                </span>
              ) : (
                <span key={index} />
              ),
            )}
          </div>
        ))}
      </div>
      <ul className={styles.legend}>
        {HOUR_STATUSES.filter((status) => counts[status] > 0).map((status) => (
          <li key={status}>
            <span className={classNames(styles.key, styles[status])} />
            {hourState(status).label}, {counts[status]}
          </li>
        ))}
      </ul>
    </Card>
  );
}
