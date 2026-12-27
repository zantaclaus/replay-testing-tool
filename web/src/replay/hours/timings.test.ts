import { replayTimingsSchema, type AttemptTimings } from '../../api/replays';
import { sample } from '../../test/contract';
import { attemptRow, everyAttempt, timeByStep } from './timings';

const timings = (name = 'replay.timings') => replayTimingsSchema.parse(sample(name));

const attemptsAt = (hour: string, name?: string): AttemptTimings[] =>
  timings(name).hours.find((candidate) => candidate.hour === hour)?.attempts ?? [];

const attemptOf = (hour: string, number: number, name?: string): AttemptTimings => {
  const attempt = attemptsAt(hour, name).find((candidate) => candidate.number === number);
  if (!attempt) throw new Error(`no attempt ${number} at ${hour}`);
  return attempt;
};

it('the time of every attempt of every hour adds up step by step', () => {
  const steps = timeByStep(everyAttempt(timings()));

  expect(steps.map(({ label, millis }) => [label, millis])).toEqual([
    ['Queue', 3020 + 3040 + 4010 + 23100 + 50200],
    ['Image', 1840 + 12],
    ['JVM start', 9650 + 9810 + 9700],
    ['Wait', 310 + 280 + 120],
    ['Replay', 60480 + 56120],
    ['Save', 420 + 390],
  ]);
  expect(steps.map((step) => step.percent)).toEqual(['36%', '1%', '13%', '0%', '50%', '0%']);
});

it('with no attempts no step has time or a share', () => {
  expect(timeByStep([]).every((step) => step.millis === 0 && step.percent === '0%')).toBe(true);
});

it('a saved attempt reached every step', () => {
  const row = attemptRow(attemptOf('2026120800', 1), 'Asia/Bangkok');

  expect(row).toMatchObject({
    number: 1,
    instance: '5b0c7e1a',
    ending: 'Saved',
    tone: 'green',
    window: '09:12:03 to 09:13:05',
  });
  expect(row.steps.every((step) => step.reached)).toBe(true);
});

it('an attempt that failed names its failure and the steps it never reached', () => {
  const row = attemptRow(attemptOf('2026120802', 1));

  expect(row).toMatchObject({ ending: 'Not replayed: bucket unreachable', tone: 'warn' });
  expect(row.steps.filter((step) => !step.reached).map((step) => step.label)).toEqual([
    'Replay',
    'Save',
  ]);
});

it('an attempt that lost its JVM says how', () => {
  expect(attemptRow(attemptOf('2026120802', 2))).toMatchObject({
    ending: 'JVM lost: exited 137',
    tone: 'red',
  });
});

it('an attempt that has not ended is in flight', () => {
  const row = attemptRow(attemptOf('2026120801', 1, 'replay.timings.in-flight'), 'Asia/Bangkok');

  expect(row).toMatchObject({ ending: 'In flight', tone: 'info', window: '01:58:02 to now' });
});
