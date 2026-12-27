import { aReplay, hourCounts } from '../test/replays';
import { endedBanner } from './endedBanner';

it('a replay where every hour finished needs no banner', () => {
  const done = aReplay('done', { hours: hourCounts({ total: 3, finished: 3 }) });

  expect(endedBanner(done, true)).toBeUndefined();
});

it('a done replay with failed hours says its report is partial', () => {
  const done = aReplay('done', { hours: hourCounts({ total: 3, finished: 2, failed: 1 }) });

  expect(endedBanner(done, true)).toEqual({
    tone: 'warn',
    title: 'Partial report: 1 of 3 hours failed',
    text: '2 hours finished and the numbers speak for them alone. The Hours tab says why the other failed.',
  });
});

it('a failed replay names its failure and points at the Hours tab', () => {
  const failed = aReplay('failed', { failure: 'no hour finished' });

  expect(endedBanner(failed, true)).toEqual({
    tone: 'red',
    title: 'Replay failed: no hour finished',
    text: 'The report has no runs to show. The Hours tab says why each hour failed.',
  });
});

it('a failed replay without a report says the report could not be built', () => {
  const failed = aReplay('failed', { failure: 'finalize failed' });

  expect(endedBanner(failed, false)?.text).toBe(
    'The report could not be built. The hours below show how far the replay got.',
  );
});

it('a stopped replay says how many hours finished before Stop', () => {
  const stopped = aReplay('stopped', { hours: hourCounts({ total: 3, finished: 1, stopped: 2 }) });

  expect(endedBanner(stopped, true)).toEqual({
    tone: 'warn',
    title: 'Stopped: 1 of 3 hours finished',
    text: 'The report speaks for the hours that finished before Stop.',
  });
});

it('a stopped replay whose report is on its way says that it is being built', () => {
  const stopped = aReplay('stopped', { finishedAt: undefined });

  expect(endedBanner(stopped, false)?.text).toBe('Building the report of the hours that finished.');
});

it('a stopped replay that ended without a report says the report could not be built', () => {
  const stopped = aReplay('stopped', { failure: 'finalize failed' });

  expect(endedBanner(stopped, false)?.text).toBe(
    'The report could not be built. The hours below show how far the replay got.',
  );
});
