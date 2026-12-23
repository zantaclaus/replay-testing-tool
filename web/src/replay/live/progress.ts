import type { HourProgress, ReplaySummary } from '../../api/replays';
import { verdictShares, type VerdictShare } from '../../replays/verdicts';
import { hourCountsLabel } from '../hourStatus';

export type Progress = {
  hours: {
    ended: number;
    total: number;
    /** From 0 to 1. */
    share: number;
    /** `2 running, 1 queued` */
    standing: string;
  };
  runs: {
    done: number;
    /** Known only once every hour has counted its runs. */
    total?: number;
    /** How many hours have counted their runs. */
    hoursCounted: number;
  };
  verdicts: VerdictShare[];
  /** The verdicts come from these hours only, so they lag the runs done. */
  hoursFinished: number;
};

/** How far a replay is, from its hours as they stand now. */
export function progressOf(replay: ReplaySummary, hours: HourProgress[]): Progress {
  const counts = replay.hours;
  const ended = counts.finished + counts.failed + counts.stopped;
  const totals = hours.flatMap((hour) => (hour.runsTotal === undefined ? [] : [hour.runsTotal]));
  return {
    hours: {
      ended,
      total: counts.total,
      share: counts.total === 0 ? 0 : ended / counts.total,
      standing: hourCountsLabel({ ...counts, finished: 0 }),
    },
    runs: {
      done: hours.reduce((sum, hour) => sum + hour.runsDone, 0),
      total:
        totals.length === hours.length ? totals.reduce((sum, runs) => sum + runs, 0) : undefined,
      hoursCounted: totals.length,
    },
    verdicts: verdictShares(replay.totals),
    hoursFinished: counts.finished,
  };
}
