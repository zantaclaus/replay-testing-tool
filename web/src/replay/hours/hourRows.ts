import type { ReportHour } from '../../api/report';
import type { Chip } from '../../design/FilterChips';
import { durationLabel } from '../../time/duration';
import { hourLabel, type Hour } from '../../time/hour';
import { localTime } from '../../time/instant';
import { counted } from '../../words';
import { hourCountsLabel } from '../hourStatus';

export type HourRow = {
  /** Empty for the row that sums every hour. */
  hour: Hour | '';
  /** `8 Dec 00:00`, or `3 hours` for the sum. */
  name: string;
  runs: number;
  notAMatch: number;
  mismatch: number;
  /** `1 min 0 s`; nothing for an hour that replayed no run. */
  replayTime?: string;
  attempts: number;
  /** `09:12 to 09:22`, in the reader's zone; nothing for an hour that never started. */
  window?: string;
};

const notAMatchOf = ({ totals }: ReportHour) => totals.runs - totals.matched;

const windowOf = (from: Date | undefined, to: Date | undefined, timeZone?: string) =>
  from && `${localTime(from, { timeZone })} to ${to ? localTime(to, { timeZone }) : 'now'}`;

/** One line of the Hours table. `timeZone` is the reader's own unless a test says otherwise. */
export function hourRow(hour: ReportHour, timeZone?: string): HourRow {
  return {
    hour: hour.hour,
    name: hourLabel(hour.hour),
    runs: hour.totals.runs,
    notAMatch: notAMatchOf(hour),
    mismatch: hour.totals.mismatch,
    replayTime: hour.replayMillis === undefined ? undefined : durationLabel(hour.replayMillis),
    attempts: hour.attempts,
    window: windowOf(hour.startedAt, hour.finishedAt, timeZone),
  };
}

const earliest = (instants: (Date | undefined)[]) =>
  instants.reduce((first, instant) => (instant && (!first || instant < first) ? instant : first));

const latest = (instants: (Date | undefined)[]) =>
  instants.reduce((last, instant) => (instant && (!last || instant > last) ? instant : last));

/** Every hour added up, for the foot of the table. */
export function hoursSum(hours: ReportHour[], timeZone?: string): HourRow & { standing: string } {
  const sum = (of: (hour: ReportHour) => number) =>
    hours.reduce((total, hour) => total + of(hour), 0);
  const count = (status: ReportHour['status']) =>
    hours.filter((hour) => hour.status === status).length;
  return {
    hour: '',
    name: counted(hours.length, 'hour'),
    standing: hourCountsLabel({
      queued: count('queued'),
      running: count('running'),
      finished: count('finished'),
      failed: count('failed'),
      stopped: count('stopped'),
    }),
    runs: sum((hour) => hour.totals.runs),
    notAMatch: sum(notAMatchOf),
    mismatch: sum((hour) => hour.totals.mismatch),
    replayTime: durationLabel(sum((hour) => hour.replayMillis ?? 0)),
    attempts: sum((hour) => hour.attempts),
    window: windowOf(
      earliest(hours.map((hour) => hour.startedAt)),
      latest(hours.map((hour) => hour.finishedAt)),
      timeZone,
    ),
  };
}

const FILTERS = {
  '': { label: 'All', tone: 'dark', keeps: () => true },
  failed: { label: 'Failed', tone: 'red', keeps: (hour) => hour.status === 'failed' },
  mismatch: { label: 'With Mismatch', tone: 'red', keeps: (hour) => hour.totals.mismatch > 0 },
} as const satisfies Record<
  string,
  { label: string; tone: Chip<string>['tone']; keeps: (hour: ReportHour) => boolean }
>;

export type HourFilter = keyof typeof FILTERS;

export const isHourFilter = (text: string): text is HourFilter => Object.hasOwn(FILTERS, text);

export const filterHours = (hours: ReportHour[], show: HourFilter) =>
  hours.filter(FILTERS[show].keeps);

export function hourChips(hours: ReportHour[]): Chip<HourFilter>[] {
  return (Object.keys(FILTERS) as HourFilter[]).map((value) => ({
    value,
    label: FILTERS[value].label,
    tone: FILTERS[value].tone,
    count: filterHours(hours, value).length,
  }));
}
