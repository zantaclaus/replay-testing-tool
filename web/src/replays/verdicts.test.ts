import { totals } from '../test/replays';
import { verdictShares, verdictSummary } from './verdicts';

it('each verdict has its share of all runs', () => {
  const shares = verdictShares(
    totals({ matched: 90, expectedMismatch: 6, mismatch: 3, couldNotReplay: 1 }),
  );

  expect(shares.map(({ verdict, runs, share }) => [verdict, runs, share])).toEqual([
    ['match', 90, 0.9],
    ['expected mismatch', 6, 0.06],
    ['mismatch', 3, 0.03],
    ["couldn't replay", 1, 0.01],
  ]);
});

it('every share is 0 when no run was replayed', () => {
  const shares = verdictShares(totals({}));

  expect(shares.map(({ share }) => share)).toEqual([0, 0, 0, 0]);
});

it('the verdicts keep their order and their names whatever the counts', () => {
  const shares = verdictShares(totals({ couldNotReplay: 5 }));

  expect(shares.map(({ label }) => label)).toEqual([
    'Match',
    'Expected mismatch',
    'Mismatch',
    "Couldn't replay",
  ]);
});

it('the summary names only the verdicts that have runs', () => {
  const summary = verdictSummary(verdictShares(totals({ matched: 78970, mismatch: 96 })));

  expect(summary).toBe('78,970 Match, 96 Mismatch');
});
