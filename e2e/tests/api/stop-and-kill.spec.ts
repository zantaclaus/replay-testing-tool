import { expect, test } from '@playwright/test';
import { busyHours, cleanHours } from '../../src/data';
import { plantedOutcomes, plantedRuns, reportedOutcomes, tags } from '../../src/planted';
import { attemptsOf, ended, inFlight, instancesInFlight, replayed } from '../../src/replays';
import { compose } from '../../src/stack/compose';
import { tool1, tool2 } from '../../src/tools';
import { until } from '../../src/until';

// Started on tool-1, so at one lane: an hour takes most of a second and the twelve of them several, time to act while
// hours are in flight.
const slowReplay = {
  image: tags.v2,
  handler: 'allocate-order',
  from: busyHours.from,
  to: busyHours.to,
};

test('a running replay stopped from the other instance ends stopped, with a report of the hours that finished', async () => {
  const id = await tool1.startReplay(slowReplay);
  await until(
    'an hour in flight',
    30_000,
    () => tool1.timings(id),
    (timings) => inFlight(timings).length > 0,
  );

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
  const { replay } = await replayed(tool1, { ...slowReplay, ...cleanHours });

  const stop = await tool2.stopReplay(replay.id);

  expect(stop).toEqual({ status: 409, body: { error: 'replay already ended' } });
});

test.describe('with one of the two instances killed mid-hour', () => {
  test.afterEach(async () => {
    await compose(['up', '--detach', '--wait', 'tool-1'], 120_000);
  });

  test('the replay still finishes and every hour is counted once', async () => {
    const id = await tool1.startReplay(slowReplay);
    await until(
      'hours in flight on both instances',
      30_000,
      () => tool2.timings(id),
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
    expect(report.totals.runs).toBe(plantedRuns(busyHours, busyHours));
    expect(reportedOutcomes(report)).toEqual(plantedOutcomes(busyHours, 'v2', busyHours));
  });

  test('an instance that was killed takes hours again once it is started, and the dead one leaves the queue', async () => {
    await compose(['kill', 'tool-1']);
    await compose(['up', '--detach', '--wait', 'tool-1'], 120_000);

    // Only a live instance claims an hour, so two instances in flight are the survivor and the one just started.
    const id = await tool1.startReplay(slowReplay);
    const timings = await until(
      'hours in flight on both instances',
      60_000,
      () => tool2.timings(id),
      (timings) => instancesInFlight(timings).size === 2,
    );
    await tool2.stopReplay(id);
    const { replay } = await ended(tool2, id);
    // Each instance keeps two hours in flight. The dead instance's row is counted until its lease runs out, 30 s
    // after its last heartbeat: until then the queue shows the workers of three.
    const readiness = await until(
      'the workers of two instances',
      60_000,
      () => tool1.serviceReadiness(),
      ({ queue }) => queue.workers === 4,
    );

    expect(instancesInFlight(timings).size).toBe(2);
    expect(replay.status).toBe('stopped');
    expect(readiness).toMatchObject({ database: 'ok', registry: 'ok', bucket: 'ok' });
  });
});
