import {
  replayDetailSchema,
  replayListSchema,
  type ReplayDetail,
  type ReplaySummary,
} from '../api/replays';
import type { Report } from '../api/report';
import { sample } from './contract';

/** The replays of `contract/replays.list.json`: queued, running, stopped, two done, failed. */
export const listedReplays = () => replayListSchema.parse(sample('replays.list')).replays;

/** The listed replay in a status, changed where a test needs it to differ. */
export function aReplay(
  status: ReplaySummary['status'],
  changes: Partial<ReplaySummary> = {},
): ReplaySummary {
  const listed = listedReplays().find((replay) => replay.status === status);
  if (!listed) return { ...aReplay('running'), status, ...changes };
  return { ...listed, ...changes };
}

export const hourCounts = (counts: Partial<ReplaySummary['hours']>): ReplaySummary['hours'] => ({
  total: 0,
  queued: 0,
  running: 0,
  finished: 0,
  failed: 0,
  stopped: 0,
  ...counts,
});

export const totals = (counts: Partial<ReplaySummary['totals']>): ReplaySummary['totals'] => {
  const filled = {
    matched: 0,
    expectedMismatch: 0,
    mismatch: 0,
    couldNotReplay: 0,
    replayErrors: 0,
    ...counts,
  };
  const runs = filled.matched + filled.expectedMismatch + filled.mismatch + filled.couldNotReplay;
  return { runs, errorShare: runs === 0 ? 0 : filled.replayErrors / runs, ...filled };
};

/** The replay of a `contract/replay.*.json` sample, as the client reads it. */
export const sampleReplay = (name: string): ReplayDetail =>
  replayDetailSchema.parse(sample(`replay.${name}`));

/** The report of a sample that has one. */
export function sampleReport(name: string): Report {
  const { report } = sampleReplay(name);
  if (!report) throw new Error(`replay.${name} has no report`);
  return report;
}
