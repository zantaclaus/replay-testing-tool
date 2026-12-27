import { expect, test } from '@playwright/test';
import { busiestHour, busyHours } from '../src/data';
import { machine, writeBench } from '../src/measurements';
import { plantedRuns, tags } from '../src/planted';
import { replayed } from '../src/replays';
import { startTool1WithLanes } from '../src/stack/compose';
import type { HourRange } from '../src/stack/mockData';
import { tool1 } from '../src/tools';

interface Configuration {
  lanes: number;
  coverage: boolean;
}

interface Measured extends Configuration {
  /** Median replay times of the busiest hour, in milliseconds. */
  fresh: number;
  warm: number;
}

/** The lane counts measured, each with coverage on, and with coverage off as well where that is compared. */
const laneCounts = [
  { lanes: 1, coverages: [true] },
  { lanes: 2, coverages: [true] },
  { lanes: 4, coverages: [true] },
  { lanes: 8, coverages: [true, false] },
];
const rounds = 3;

/** A replay JVM is started for each replay, so an hour replayed alone is replayed by a JVM that has run nothing yet. */
const alone: HourRange = { from: busiestHour, to: busiestHour };
/** Four hours, some 160,000 runs, come before the hour measured, in the same JVM. */
const afterFourHours: HourRange = { from: busyHours.from, to: busiestHour };

const runs = plantedRuns(busyHours, alone);

/** How long the busiest hour spent replaying its runs, first run to last, as the timings say. */
async function replayMillisOfBusiestHour(hours: HourRange, { lanes, coverage }: Configuration) {
  const { replay } = await replayed(tool1, {
    image: tags.v1,
    handler: 'allocate-order',
    ...hours,
    coverage,
  });
  expect(replay.lanes).toBe(lanes);
  const timings = await tool1.timings(replay.id);
  const saved = timings.hours
    .find(({ hour }) => hour === busiestHour)
    ?.attempts.find((attempt) => attempt.cause === 'saved');
  if (saved?.replayMillis === undefined) throw new Error(`hour ${busiestHour} was not saved`);
  return saved.replayMillis;
}

const median = (values: number[]) =>
  values.toSorted((one, other) => one - other)[Math.floor(values.length / 2)] ?? 0;

/**
 * Measures replays with coverage on and off in turn, round by round, so that a machine that gets slower or a cache that
 * gets warmer is the same for both.
 */
async function measuredAt(lanes: number, coverages: boolean[]): Promise<Measured[]> {
  await startTool1WithLanes(lanes);
  const sides = coverages.map((coverage) => ({
    configuration: { lanes, coverage },
    fresh: [] as number[],
    warm: [] as number[],
  }));
  for (let round = 0; round < rounds; round++) {
    for (const { configuration, fresh, warm } of sides) {
      fresh.push(await replayMillisOfBusiestHour(alone, configuration));
      warm.push(await replayMillisOfBusiestHour(afterFourHours, configuration));
    }
  }
  return sides.map(({ configuration, fresh, warm }) => ({
    ...configuration,
    fresh: median(fresh),
    warm: median(warm),
  }));
}

const seconds = (millis: number) => (millis / 1000).toFixed(2);
const runsPerSecond = (millis: number) =>
  (Math.round(runs / (millis / 1000) / 1000) * 1000).toLocaleString('en-US');

test('the busiest hour replays within the target and faster without coverage, and its times are written to docs/measurements.md', async () => {
  const measured: Measured[] = [];
  for (const { lanes, coverages } of laneCounts) {
    measured.push(...(await measuredAt(lanes, coverages)));
  }

  const oneLane = measured[0]?.warm ?? 0;
  await writeBench(
    [
      `Measured ${new Date().toISOString().slice(0, 10)} by \`make bench\` on: ${await machine()}.`,
      '',
      `Hour ${busiestHour}, ${runs.toLocaleString('en-US')} runs, image v1, one tool instance. Each figure is the median of ${rounds} replays.`,
      '',
      '| Lanes | Coverage | Fresh JVM, s | runs/s | Warm JVM, s | runs/s | Warm speed-up over 1 lane |',
      '|---|---|---|---|---|---|---|',
      ...measured.map(
        ({ lanes, coverage, fresh, warm }) =>
          `| ${lanes} | ${coverage ? 'on' : 'off'} | ${seconds(fresh)} | ${runsPerSecond(fresh)} | ${seconds(warm)} | ${runsPerSecond(warm)} | ${(oneLane / warm).toFixed(1)}× |`,
      ),
    ].join('\n'),
  );
  const [withCoverage, withoutCoverage] = measured.filter(({ lanes }) => lanes === 8);
  // The target of the requirement: an hour of 50,000 runs in under two minutes with coverage on, on eight cores.
  expect(withCoverage?.fresh).toBeLessThan(120_000);
  // It also asks that a replay without coverage spends less time replaying. The coverage agent only slows the handler's
  // own classes, and the sample handler is small next to the decoding and comparing around it, so no ratio is asserted.
  expect(withoutCoverage?.warm).toBeLessThan(withCoverage?.warm ?? 0);
});
