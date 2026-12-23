import { sampleReplay } from '../../test/replays';
import { progressOf } from './progress';

const { replay, hours } = sampleReplay('running');

it('hours that finished, failed or stopped have ended; the others are told by status', () => {
  expect(progressOf(replay, hours).hours).toEqual({
    ended: 1,
    total: 4,
    share: 0.25,
    standing: '2 running, 1 queued',
  });
});

it('runs done add up every hour, and the total waits for every hour to count its runs', () => {
  expect(progressOf(replay, hours).runs).toEqual({
    done: 41627 + 31200 + 9700,
    total: undefined,
    hoursCounted: 2,
  });
});

it('the total of runs is known once every hour has counted', () => {
  const counted = hours.map((hour) => ({ ...hour, runsTotal: 50000 }));

  expect(progressOf(replay, counted).runs.total).toBe(200000);
});

it('the verdicts so far come from the hours that finished', () => {
  const progress = progressOf(replay, hours);

  expect(progress.hoursFinished).toBe(1);
  expect(progress.verdicts.map(({ label, runs }) => `${runs} ${label}`)).toEqual([
    '41180 Match',
    '322 Expected mismatch',
    '44 Mismatch',
    "81 Couldn't replay",
  ]);
});
