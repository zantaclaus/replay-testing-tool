import { hasEnded, type ReplaySummary } from '../api/replays';
import { formatCount } from '../words';
import { verdictShares, verdictSummary, type VerdictShare } from './verdicts';

export type ReplayResult =
  | { reported: false; text: string }
  | {
      reported: true;
      /** `No Mismatch`, `96 Mismatch` or, when not every hour finished, `Partial, 96 Mismatch`. */
      text: string;
      hasMismatch: boolean;
      shares: VerdictShare[];
      /** The verdict bar in words. */
      summary: string;
    };

/** What a replay found, as the Replays list tells it. */
export function replayResult(replay: ReplaySummary): ReplayResult {
  if (!hasEnded(replay)) return { reported: false, text: 'No report yet' };
  if (replay.totals.runs === 0) return { reported: false, text: 'No runs replayed' };

  const { mismatch } = replay.totals;
  const mismatches = mismatch === 0 ? 'No Mismatch' : `${formatCount(mismatch)} Mismatch`;
  const partial = replay.hours.finished < replay.hours.total;
  const shares = verdictShares(replay.totals);
  return {
    reported: true,
    text: partial ? `Partial, ${mismatches}` : mismatches,
    hasMismatch: mismatch > 0,
    shares,
    summary: verdictSummary(shares),
  };
}
