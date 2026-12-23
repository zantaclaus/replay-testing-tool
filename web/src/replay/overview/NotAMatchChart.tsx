import type { ReportHour } from '../../api/report';
import { Card, CardTitle } from '../../design/Card';
import { Fill } from '../../design/motion';
import text from '../../design/text.module.css';
import { VerdictDot } from '../../design/VerdictBar';
import { verdictLabel } from '../../replays/verdicts';
import { HOUR_ZONE } from '../../time/hour';
import { counted } from '../../words';
import { GROUP_VERDICTS } from '../not-a-match/groups';
import { notAMatchSeries, SCALE_STEPS, type NotAMatchColumn } from './notAMatchSeries';
import styles from './OverviewTab.module.css';

const colourOf = {
  mismatch: 'var(--verdict-mismatch)',
  "couldn't replay": 'var(--verdict-could-not-replay)',
  'expected mismatch': 'var(--verdict-expected-mismatch)',
} as const;

const titleOf = ({ name, runs }: NotAMatchColumn) =>
  `${name}: ${GROUP_VERDICTS.map((verdict) => `${runs[verdict].toLocaleString('en-US')} ${verdictLabel(verdict)}`).join(', ')}`;

/** Runs that are not a Match over the hours of the replay, stacked by verdict. */
export function NotAMatchChart({ hours }: { hours: ReportHour[] }) {
  const { per, columns, step } = notAMatchSeries(hours);
  const top = step * SCALE_STEPS;
  const tallest = Math.max(0, ...columns.map((column) => column.total));
  return (
    <Card aria-labelledby="not-a-match-chart">
      <div className={styles.chartHead}>
        <div>
          <CardTitle id="not-a-match-chart">Not a Match per {per}</CardTitle>
          <span className={text.muted}>{HOUR_ZONE}. Point at a column for its counts.</span>
        </div>
        <ul className={styles.chartLegend}>
          {GROUP_VERDICTS.map((verdict) => (
            <li key={verdict}>
              <VerdictDot verdict={verdict} />
              {verdictLabel(verdict)}
            </li>
          ))}
        </ul>
      </div>
      <div
        role="img"
        aria-label={`Runs that are not a Match per ${per}: at most ${counted(tallest, 'run')} in one ${per}.`}
        className={styles.plot}
      >
        {Array.from({ length: SCALE_STEPS + 1 }, (_, line) => (
          <div key={line}>
            <div className={styles.gridLine} style={{ bottom: `${(line / SCALE_STEPS) * 100}%` }} />
            <span className={styles.scale} style={{ bottom: `${(line / SCALE_STEPS) * 100}%` }}>
              {(line * step).toLocaleString('en-US')}
            </span>
          </div>
        ))}
        <div className={styles.columns}>
          {columns.map((column) => (
            <div key={column.name} className={styles.column}>
              <Fill
                upright
                share={column.total / top}
                className={styles.stack}
                title={titleOf(column)}
              >
                {GROUP_VERDICTS.filter((verdict) => column.runs[verdict] > 0).map((verdict) => (
                  <span
                    key={verdict}
                    className={styles.part}
                    style={{ flexGrow: column.runs[verdict], background: colourOf[verdict] }}
                  />
                ))}
              </Fill>
            </div>
          ))}
        </div>
      </div>
      <div className={styles.ticks} aria-hidden="true">
        {columns.map((column) => (
          <span key={column.name} className={styles.tick}>
            {column.tick}
          </span>
        ))}
      </div>
    </Card>
  );
}
