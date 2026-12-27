import type { Verdict } from '../api/report';
import type { Totals } from '../api/totals';
import type { BarSegment } from '../design/SegmentBar';
import type { Tone } from '../design/tone';
import { formatCount } from '../words';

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

const colourOf: Record<Verdict, string> = {
  match: 'var(--verdict-match)',
  'expected mismatch': 'var(--verdict-expected-mismatch)',
  mismatch: 'var(--verdict-mismatch)',
  "couldn't replay": 'var(--verdict-could-not-replay)',
};

export const verdictColour = (verdict: Verdict) => colourOf[verdict];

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

/** The shares as the parts of a bar, each in the colour of its verdict. */
export const verdictSegments = (shares: VerdictShare[]): BarSegment[] =>
  shares.map(({ verdict, share }) => ({ key: verdict, colour: colourOf[verdict], share }));

/** `78,970 Match, 623 Expected mismatch`: the verdicts that have runs, for a screen reader. */
export const verdictSummary = (shares: VerdictShare[]) =>
  shares
    .filter(({ runs }) => runs > 0)
    .map(({ runs, label }) => `${formatCount(runs)} ${label}`)
    .join(', ');
