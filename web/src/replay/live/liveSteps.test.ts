import { aReplay, hourCounts } from '../../test/replays';
import { isLive, stepsOf, type LiveReplay } from './liveSteps';

const live = (...replay: Parameters<typeof aReplay>) => aReplay(...replay) as LiveReplay;

const told = (replay: LiveReplay) =>
  stepsOf(replay).map(({ label, detail, state }) => `${label}: ${detail} (${state})`);

it('a queued replay waits at the first step, with its place in the queue', () => {
  const queued = live('queued', { queuePosition: 3, hours: hourCounts({ total: 3, queued: 3 }) });

  expect(told(queued)).toEqual([
    'Queued: Position 3 (waiting)',
    'Running: 3 hours (next)',
    'Finalizing: Builds the report (next)',
    'Done: Sign-off answer (next)',
  ]);
});

it('the replay at the head of the queue is next in line', () => {
  expect(stepsOf(live('queued', { queuePosition: 1 }))[0]?.detail).toBe('Next in line');
});

it('a running replay has waited, and tells the share of its hours that ended', () => {
  const running = live('running', {
    requestedAt: new Date('2026-12-12T18:57:40Z'),
    startedAt: new Date('2026-12-12T18:58:02Z'),
    hours: hourCounts({ total: 4, finished: 1, running: 2, queued: 1 }),
  });

  expect(told(running).slice(0, 2)).toEqual([
    'Queued: Waited 22.0 s (done)',
    'Running: 25%, 1 of 4 hours (current)',
  ]);
});

it('a finalizing replay has replayed its hours and is building the report', () => {
  const finalizing = live('finalizing', { hours: hourCounts({ total: 4, finished: 4 }) });

  expect(told(finalizing).slice(1)).toEqual([
    'Running: 4 hours (done)',
    'Finalizing: Building the report (current)',
    'Done: Sign-off answer (next)',
  ]);
});

it('a replay is live until it is done, failed or stopped', () => {
  expect(isLive(aReplay('queued'))).toBe(true);
  expect(isLive(aReplay('finalizing'))).toBe(true);
  expect(isLive(aReplay('done'))).toBe(false);
  expect(isLive(aReplay('stopped'))).toBe(false);
});
