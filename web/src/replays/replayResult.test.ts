import { aReplay, hourCounts, totals } from '../test/replays';
import { replayResult } from './replayResult';

it('a replay that has not ended has no report yet', () => {
  for (const status of ['queued', 'running', 'finalizing'] as const)
    expect(replayResult(aReplay(status))).toEqual({ reported: false, text: 'No report yet' });
});

it('a replay that ended without a single run has nothing to report', () => {
  const failed = aReplay('failed', { totals: totals({}) });

  expect(replayResult(failed)).toEqual({ reported: false, text: 'No runs replayed' });
});

it('a replay that is ready to sign off has no Mismatch', () => {
  const ready = aReplay('done', {
    readyToSignOff: true,
    hours: hourCounts({ total: 3, finished: 3 }),
    totals: totals({ matched: 116791 }),
  });

  expect(replayResult(ready)).toMatchObject({
    reported: true,
    ready: true,
    text: 'No Mismatch',
    hasMismatch: false,
    summary: '116,791 Match',
  });
});

it('a replay with Mismatch runs counts them', () => {
  const notReady = aReplay('done', {
    readyToSignOff: false,
    hours: hourCounts({ total: 24, finished: 24 }),
    totals: totals({ matched: 9000, mismatch: 1352 }),
  });

  expect(replayResult(notReady)).toMatchObject({
    ready: false,
    text: '1,352 Mismatch',
    hasMismatch: true,
  });
});

it('a replay whose hours did not all finish has a partial result', () => {
  const stopped = aReplay('stopped', {
    hours: hourCounts({ total: 72, finished: 31, stopped: 41 }),
    totals: totals({ matched: 500, mismatch: 2240 }),
  });

  expect(replayResult(stopped)).toMatchObject({ ready: false, text: 'Partial, 2,240 Mismatch' });
});
