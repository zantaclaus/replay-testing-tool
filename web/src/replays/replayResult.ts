import { hasEnded, type ReplaySummary } from '../api/replays';
import { verdictShares, verdictSummary, type VerdictShare } from './verdicts';

export type ReplayResult =
  | { reported: false; text: string }
  | {
      reported: true;
      ready: boolean;
      /** `No Mismatch`, `96 Mismatch` or, when not every hour finished, `Partial, 96 Mismatch`. */
      text: string;
      hasMismatch: boolean;
      shares: VerdictShare[];
      /** The verdict bar in words. */
      summary: string;
    };

/** What a replay found, as the Replays list tells it. */
export function replayResult(replay: ReplaySummary): ReplayResult {
  if (!hasEnded(replay.status)) return { reported: false, text: 'No report yet' };
  if (replay.totals.runs === 0) return { reported: false, text: 'No runs replayed' };

  const { mismatch } = replay.totals;
  const mismatches =
    mismatch === 0 ? 'No Mismatch' : `${mismatch.toLocaleString('en-US')} Mismatch`;
  const partial = replay.hours.finished < replay.hours.total;
  const shares = verdictShares(replay.totals);
  return {
    reported: true,
    ready: replay.readyToSignOff === true,
    text: partial ? `Partial, ${mismatches}` : mismatches,
    hasMismatch: mismatch > 0,
    shares,
    summary: verdictSummary(shares),
  };
}
