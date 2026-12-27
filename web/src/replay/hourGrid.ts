import type { HourProgress } from '../api/replays';
import { dateOf, hourDayLabel, hourLabel, hourOfDay, type Hour } from '../time/hour';
import { counted, formatCount } from '../words';

export type HourCell = {
  hour: Hour;
  status: HourProgress['status'];
  /** `8 Dec 01:00, running, 12,400 of 38,214 runs, attempt 1` */
  title: string;
  /** How far a running hour is, from 0 to 1, once its runs are counted. */
  share?: number;
  /** `2x`, for an hour that needed more than one attempt. */
  attempts?: string;
};

export type HourGridDay = {
  /** `8 Dec` */
  day: string;
  /** One place per hour of the day; empty where the replay has no hour. */
  cells: (HourCell | undefined)[];
};

const HOURS_A_DAY = 24;

/** The hours of a replay laid out as one row per Asia/Bangkok day. */
export function hourGrid(hours: HourProgress[]): HourGridDay[] {
  const days = new Map<string, HourGridDay>();
  for (const hour of hours) {
    const date = dateOf(hour.hour);
    const day = days.get(date) ?? {
      day: hourDayLabel(hour.hour),
      cells: Array.from<HourCell | undefined>({ length: HOURS_A_DAY }),
    };
    day.cells[hourOfDay(hour.hour)] = cellOf(hour);
    days.set(date, day);
  }
  return [...days.values()];
}

function cellOf(hour: HourProgress): HourCell {
  return {
    hour: hour.hour,
    status: hour.status,
    title: [hourLabel(hour.hour), ...standing(hour)].join(', '),
    share: hour.status === 'running' && hour.runsTotal ? hour.runsDone / hour.runsTotal : undefined,
    attempts: hour.attempt > 1 ? `${hour.attempt}x` : undefined,
  };
}

function standing(hour: HourProgress): string[] {
  const attempts = hour.attempt > 1 ? [counted(hour.attempt, 'attempt')] : [];
  switch (hour.status) {
    case 'queued':
    case 'stopped':
      return [hour.status];
    case 'running':
      return [
        'running',
        hour.runsTotal === undefined
          ? `${counted(hour.runsDone, 'run')} so far`
          : `${formatCount(hour.runsDone)} of ${counted(hour.runsTotal, 'run')}`,
        `attempt ${hour.attempt}`,
      ];
    case 'finished':
      return ['finished', counted(hour.runsDone, 'run'), ...attempts];
    case 'failed':
      return [hour.failure ? `failed: ${hour.failure}` : 'failed', ...attempts];
  }
}
