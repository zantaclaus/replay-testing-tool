import type { ReportHour } from '../../api/report';
import { dateOf, hourDayLabel, hourLabel, hourOfDay, hourOfDayLabel } from '../../time/hour';
import type { GroupVerdict } from '../not-a-match/groups';

export type NotAMatchColumn = {
  /** `8 Dec 13:00` or `8 Dec` */
  name: string;
  /** Under the column: `13`, or `8 Dec`. Empty where a label would crowd its neighbours. */
  tick: string;
  runs: Record<GroupVerdict, number>;
  total: number;
};

export type NotAMatchSeries = {
  per: 'hour' | 'day';
  columns: NotAMatchColumn[];
  /** The scale has four steps of this many runs; its top is at or above the tallest column. */
  step: number;
};

const HOURLY_UP_TO = 48;
const EVERY_HOUR_TICKED_UP_TO = 12;
const TICK_EVERY_HOURS = 6;
export const SCALE_STEPS = 4;

const runsOf = ({ totals }: ReportHour): NotAMatchColumn['runs'] => ({
  'expected mismatch': totals.expectedMismatch,
  "couldn't replay": totals.couldNotReplay,
  mismatch: totals.mismatch,
});

const sumOf = (runs: NotAMatchColumn['runs']) =>
  runs['expected mismatch'] + runs["couldn't replay"] + runs.mismatch;

/** Runs that are not a Match, a column per hour for a short replay and per day for a long one. */
export function notAMatchSeries(hours: ReportHour[]): NotAMatchSeries {
  const per = hours.length <= HOURLY_UP_TO ? 'hour' : 'day';
  const columns =
    per === 'hour'
      ? hours.map((hour, index) =>
          hourColumn(hour, index === 0 || hours.length <= EVERY_HOUR_TICKED_UP_TO),
        )
      : dayColumns(hours);
  const tallest = Math.max(0, ...columns.map((column) => column.total));
  return { per, columns, step: roundStep(tallest / SCALE_STEPS) };
}

function hourColumn(hour: ReportHour, alwaysTicked: boolean): NotAMatchColumn {
  const runs = runsOf(hour);
  const ofDay = hourOfDay(hour.hour);
  return {
    name: hourLabel(hour.hour),
    tick: alwaysTicked || ofDay % TICK_EVERY_HOURS === 0 ? hourOfDayLabel(ofDay) : '',
    runs,
    total: sumOf(runs),
  };
}

function dayColumns(hours: ReportHour[]): NotAMatchColumn[] {
  const days = new Map<string, { name: string; runs: NotAMatchColumn['runs'] }>();
  for (const hour of hours) {
    const date = dateOf(hour.hour);
    const runs = runsOf(hour);
    const before = days.get(date)?.runs;
    days.set(date, {
      name: hourDayLabel(hour.hour),
      runs: before
        ? {
            'expected mismatch': before['expected mismatch'] + runs['expected mismatch'],
            "couldn't replay": before["couldn't replay"] + runs["couldn't replay"],
            mismatch: before.mismatch + runs.mismatch,
          }
        : runs,
    });
  }
  return [...days.values()].map(({ name, runs }) => ({
    name,
    tick: name,
    runs,
    total: sumOf(runs),
  }));
}

/** A round number at or above `raw`: 111.75 becomes 150, 1.25 becomes 2. Never a fraction. */
function roundStep(raw: number): number {
  if (raw <= 1) return 1;
  const power = 10 ** Math.floor(Math.log10(raw));
  const steps = power === 1 ? [1, 2, 3, 4, 5, 6, 8, 10] : [1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10];
  return (steps.find((step) => step * power >= raw) ?? 10) * power;
}
