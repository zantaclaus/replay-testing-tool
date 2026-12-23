import type { Verdict } from '../api/report';
import type { Totals } from '../api/totals';
import type { Tone } from '../design/tone';

/** The verdicts in the order every bar, legend and table shows them. */
export const VERDICTS = [
  'match',
  'expected mismatch',
  'mismatch',
  "couldn't replay",
] as const satisfies Verdict[];

const labelOf: Record<Verdict, string> = {
  match: 'Match',
  'expected mismatch': 'Expected mismatch',
  mismatch: 'Mismatch',
  "couldn't replay": "Couldn't replay",
};

export const verdictLabel = (verdict: Verdict) => labelOf[verdict];

const toneOf: Record<Verdict, Tone> = {
  match: 'green',
  'expected mismatch': 'purple',
  mismatch: 'red',
  "couldn't replay": 'warn',
};

export const verdictTone = (verdict: Verdict) => toneOf[verdict];

const runsOf = (totals: Totals): Record<Verdict, number> => ({
  match: totals.matched,
  'expected mismatch': totals.expectedMismatch,
  mismatch: totals.mismatch,
  "couldn't replay": totals.couldNotReplay,
});

export type VerdictShare = { verdict: Verdict; label: string; runs: number; share: number };

/** Each verdict's runs and its share of all runs, from 0 to 1. With no runs every share is 0. */
export function verdictShares(totals: Totals): VerdictShare[] {
  const runs = runsOf(totals);
  return VERDICTS.map((verdict) => ({
    verdict,
    label: labelOf[verdict],
    runs: runs[verdict],
    share: totals.runs === 0 ? 0 : runs[verdict] / totals.runs,
  }));
}

/** `78,970 Match, 623 Expected mismatch`: the verdicts that have runs, for a screen reader. */
export const verdictSummary = (shares: VerdictShare[]) =>
  shares
    .filter(({ runs }) => runs > 0)
    .map(({ runs, label }) => `${runs.toLocaleString('en-US')} ${label}`)
    .join(', ');
