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

it('the list of replays is not asked again once every replay has ended', () => {
  const ended = [aReplay('done'), aReplay('failed'), aReplay('stopped')];

  expect(pollOf.replays({ replays: ended })).toBe(false);
  expect(pollOf.replays({ replays: [] })).toBe(false);
});

it('a replay is asked again every 3 s while it is queued or running, and not once it has ended', () => {
  expect(pollOf.replay(detail('replay.queued'))).toBe(3_000);
  expect(pollOf.replay(detail('replay.running'))).toBe(3_000);
  expect(pollOf.replay(detail('replay.done-ready'))).toBe(false);
  expect(pollOf.replay(detail('replay.failed'))).toBe(false);
  expect(pollOf.replay(detail('replay.stopped'))).toBe(false);
});

it('the speed tests are asked again every 3 s only while one is running', () => {
  const running = speedTest('pull-test.running');
  const done = speedTest('pull-test.done');

  expect(pollOf.speedTests({ speedTests: [done, running] })).toBe(3_000);
  expect(pollOf.speedTests({ speedTests: [done] })).toBe(false);
});

it('nothing is asked again before the first answer', () => {
  expect(pollOf.replays(undefined)).toBe(false);
  expect(pollOf.replay(undefined)).toBe(false);
  expect(pollOf.speedTests(undefined)).toBe(false);
});
