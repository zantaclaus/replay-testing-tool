import { expect, test } from '@playwright/test';
import { cleanHours, threeDays } from '../../src/data';
import { plantedOutcomes, plantedRuns, reportedOutcomes } from '../../src/planted';
import {
  attemptsOf,
  ended,
  inFlight,
  instancesInFlight,
  replayed,
  stopped,
  threeDayReplay,
  whileRunning,
} from '../../src/replays';
import { compose } from '../../src/stack/compose';
import { tool1, tool2 } from '../../src/tools';
import { until } from '../../src/until';

test('a running replay stopped from the other instance ends stopped, with a report of the hours that finished', async () => {
  const id = await tool1.startReplay(threeDayReplay);
  await whileRunning('an hour in flight', tool1, id, (timings) => inFlight(timings).length > 0);

  const stop = await tool2.stopReplay(id);
  const { replay, report } = await ended(tool1, id);

  expect(stop.status).toBe(204);
  expect(replay.status).toBe('stopped');
  expect(replay.hours.stopped).toBeGreaterThan(0);
  expect(replay.hours.queued + replay.hours.running).toBe(0);
  expect(report.totals.runs).toBe(replay.totals.runs);
  expect(inFlight(await tool1.timings(id))).toEqual([]);
});

test('Stop is refused once a replay has ended', async () => {
  const { replay } = await replayed(tool1, { ...threeDayReplay, ...cleanHours });

  const stop = await tool2.stopReplay(replay.id);

  expect(stop).toEqual({ status: 409, body: { error: 'replay already ended' } });
});

test.describe('with one of the two instances killed', () => {
  test.afterEach(async () => {
    await compose(['up', '--detach', '--wait', 'tool-1'], 120_000);
  });

  test('a replay it had hours of in flight still finishes, with every hour counted once', async () => {
    const id = await tool1.startReplay(threeDayReplay);
    await whileRunning(
      'hours in flight on both instances',
      tool2,
      id,
      (timings) => instancesInFlight(timings).size === 2,
    );

    await compose(['kill', 'tool-1']);
    // The survivor takes the dead instance's hours when their lease runs out, 30 s after its last heartbeat.
    const { replay, report } = await ended(tool2, id);

    const timings = await tool2.timings(id);
    const savedPerHour = timings.hours.map(
      (hour) => hour.attempts.filter((attempt) => attempt.cause === 'saved').length,
    );
    expect(replay.status).toBe('done');
    expect(attemptsOf(timings).map((attempt) => attempt.cause)).toContain('lease lost');
    expect(savedPerHour).toEqual(timings.hours.map(() => 1));
    expect(report.totals.runs).toBe(plantedRuns(threeDays, threeDays));
    expect(reportedOutcomes(report)).toEqual(plantedOutcomes(threeDays, 'v2', threeDays));
  });

  test('it takes hours again once it is started', async () => {
    await compose(['kill', 'tool-1']);
    await compose(['up', '--detach', '--wait', 'tool-1'], 120_000);

    // Only a live instance claims an hour, so two instances in flight are the survivor and the one just started.
    const id = await tool1.startReplay(threeDayReplay);
    await whileRunning(
      'hours in flight on both instances',
      tool2,
      id,
      (timings) => instancesInFlight(timings).size === 2,
    );
    const { replay } = await stopped(tool2, id);

    expect(replay.status).toBe('stopped');
  });

  test('the queue no longer counts its workers once its lease has run out', async () => {
    const { queue: before } = await tool2.serviceReadiness();
    await compose(['kill', 'tool-1']);

    // Each instance keeps two hours in flight, so it counts as two workers.
    const { queue: after } = await until(
      'the workers of one instance',
      60_000,
      () => tool2.serviceReadiness(),
      ({ queue }) => queue.workers === 2,
    );

    expect(before.workers).toBeGreaterThan(after.workers);
  });
});
