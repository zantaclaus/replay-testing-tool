import { sample } from '../test/contract';
import { aReplay } from '../test/replays';
import { pollOf } from './queries';
import { replayDetailSchema } from './replays';
import { speedTestSchema } from './speedTests';

const detail = (name: string) => replayDetailSchema.parse(sample(name));
const speedTest = (name: string) => speedTestSchema.parse(sample(name));

it('the list of replays is asked again every 3 s while a replay has not ended', () => {
  expect(pollOf.replays({ replays: [aReplay('done'), aReplay('queued')] })).toBe(3_000);
  expect(pollOf.replays({ replays: [aReplay('done'), aReplay('running')] })).toBe(3_000);
  expect(pollOf.replays({ replays: [aReplay('finalizing')] })).toBe(3_000);
});

it('the list of replays is asked again every 3 s while a stopped replay waits for its report', () => {
  const stopped = aReplay('stopped', { finishedAt: undefined });

  expect(pollOf.replays({ replays: [stopped] })).toBe(3_000);
});

it('the list of replays is asked again every 30 s once every replay has ended, for a replay started elsewhere', () => {
  const ended = [aReplay('done'), aReplay('failed'), aReplay('stopped')];

  expect(pollOf.replays({ replays: ended })).toBe(30_000);
  expect(pollOf.replays({ replays: [] })).toBe(30_000);
});

it('a replay is asked again every 3 s while it is queued or running, and not once it has ended', () => {
  expect(pollOf.replay(detail('replay.queued'))).toBe(3_000);
  expect(pollOf.replay(detail('replay.running'))).toBe(3_000);
  expect(pollOf.replay(detail('replay.done'))).toBe(false);
  expect(pollOf.replay(detail('replay.failed'))).toBe(false);
  expect(pollOf.replay(detail('replay.stopped'))).toBe(false);
});

it('a stopped replay is asked again every 3 s until its report is built', () => {
  const ended = detail('replay.stopped');
  const stopped = { ...ended, replay: { ...ended.replay, finishedAt: undefined } };

  expect(pollOf.replay({ ...stopped, report: undefined })).toBe(3_000);
});

it('the speed tests are asked again every 3 s while one is running, and every 30 s otherwise', () => {
  const running = speedTest('pull-test.running');
  const done = speedTest('pull-test.done');

  expect(pollOf.speedTests({ speedTests: [done, running] })).toBe(3_000);
  expect(pollOf.speedTests({ speedTests: [done] })).toBe(30_000);
});

it('a list that has not answered yet, or failed to, is asked again every 30 s', () => {
  expect(pollOf.replays(undefined)).toBe(30_000);
  expect(pollOf.speedTests(undefined)).toBe(30_000);
});

it('one replay is not asked again before its first answer', () => {
  expect(pollOf.replay(undefined)).toBe(false);
});
