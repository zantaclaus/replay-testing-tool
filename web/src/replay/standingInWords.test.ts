import { aReplay, hourCounts } from '../test/replays';
import { standingInWords } from './standingInWords';

it('a running replay tells how many of its hours have ended', () => {
  const running = aReplay('running', { hours: hourCounts({ total: 4, finished: 1, running: 2 }) });

  expect(standingInWords(running)).toBe('Running: 1 of 4 hours ended');
});

it('a running replay names the hours that failed', () => {
  const running = aReplay('running', { hours: hourCounts({ total: 4, finished: 1, failed: 2 }) });

  expect(standingInWords(running)).toBe('Running: 3 of 4 hours ended, 2 failed');
});

it('any other replay is told by its status and what the list says under it', () => {
  expect(standingInWords(aReplay('queued', { queuePosition: 3 }))).toBe('Queued: Position 3');
  expect(standingInWords(aReplay('done', { hours: hourCounts({ total: 3, finished: 3 }) }))).toBe(
    'Done',
  );
});
