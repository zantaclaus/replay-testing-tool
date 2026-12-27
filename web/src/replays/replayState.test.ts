import { aReplay, hourCounts, totals } from '../test/replays';
import { replayState, replayStateInShort } from './replayState';

it('a queued replay tells its position in the queue', () => {
  expect(replayState(aReplay('queued', { queuePosition: 3 }))).toMatchObject({
    label: 'Queued',
    detail: 'Position 3',
    live: true,
    canStop: true,
  });
  expect(replayStateInShort(aReplay('queued', { queuePosition: 3 })).label).toBe('Queued, 3rd');
});

it('the first replay in the queue is next in line', () => {
  expect(replayState(aReplay('queued', { queuePosition: 1 })).detail).toBe('Next in line');
  expect(replayStateInShort(aReplay('queued', { queuePosition: 1 })).label).toBe('Next');
});

it('a running replay shows the share of its hours that have ended', () => {
  const running = aReplay('running', {
    hours: hourCounts({ total: 24, finished: 4, failed: 1, running: 2, queued: 17 }),
  });

  expect(replayState(running)).toMatchObject({
    label: 'Running',
    tone: 'info',
    detail: '5/24 hours',
    progress: 5 / 24,
    live: true,
    canStop: true,
  });
  expect(replayStateInShort(running).label).toBe('5/24 h');
});

it('a finalizing replay is building its report and can no longer be stopped', () => {
  expect(replayState(aReplay('finalizing'))).toMatchObject({
    label: 'Finalizing',
    detail: 'Building the report',
    live: true,
    canStop: false,
  });
});

it('a done replay says nothing more when every hour finished', () => {
  const done = aReplay('done', { hours: hourCounts({ total: 3, finished: 3 }) });

  expect(replayState(done)).toEqual({
    label: 'Done',
    tone: 'grey',
    detail: undefined,
    live: false,
    canStop: false,
  });
});

it('a done replay names the hours that failed', () => {
  const done = aReplay('done', { hours: hourCounts({ total: 3, finished: 2, failed: 1 }) });

  expect(replayState(done).detail).toBe('1 hour failed');
});

it('a done replay counts its Mismatch runs in the sidebar, if it has any', () => {
  const clean = aReplay('done', { totals: totals({ matched: 9000 }) });
  const withMismatch = aReplay('done', { totals: totals({ matched: 9000, mismatch: 1352 }) });

  expect(replayStateInShort(clean)).toEqual({ label: 'Done', tone: 'grey' });
  expect(replayStateInShort(withMismatch)).toEqual({ label: '1,352 Mismatch', tone: 'red' });
});

it('a failed replay gives its failure in the fixed words of the API', () => {
  expect(replayState(aReplay('failed', { failure: 'no hour finished' }))).toMatchObject({
    label: 'Failed',
    tone: 'red',
    detail: 'No hour finished',
  });
});

it('a stopped replay says how many of its hours ran', () => {
  const stopped = aReplay('stopped', {
    hours: hourCounts({ total: 72, finished: 31, stopped: 41 }),
  });

  expect(replayState(stopped)).toMatchObject({
    label: 'Stopped',
    tone: 'warn',
    detail: '31 of 72 hours ran',
  });
});
