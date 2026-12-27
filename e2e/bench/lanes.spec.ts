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

const configurations: Configuration[] = [
  { lanes: 1, coverage: true },
  { lanes: 2, coverage: true },
  { lanes: 4, coverage: true },
  { lanes: 8, coverage: true },
  { lanes: 8, coverage: false },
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

async function medianOf(times: number, measure: () => Promise<number>): Promise<number> {
  const measured: number[] = [];
  for (let time = 0; time < times; time++) measured.push(await measure());
  return measured.toSorted((one, other) => one - other)[Math.floor(times / 2)] ?? 0;
}

const seconds = (millis: number) => (millis / 1000).toFixed(2);
const runsPerSecond = (millis: number) =>
  (Math.round(runs / (millis / 1000) / 1000) * 1000).toLocaleString('en-US');

test('the busiest hour replays within the target, and its time per lane count is written to docs/measurements.md', async () => {
  const measured = [];
  for (const configuration of configurations) {
    await startTool1WithLanes(configuration.lanes);
    measured.push({
      ...configuration,
      fresh: await medianOf(rounds, () => replayMillisOfBusiestHour(alone, configuration)),
      warm: await medianOf(rounds, () => replayMillisOfBusiestHour(afterFourHours, configuration)),
    });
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
  // The target of the requirement: an hour of 50,000 runs in under two minutes with coverage on, on eight cores.
  const eightLanes = measured.find(({ lanes, coverage }) => lanes === 8 && coverage);
  expect(eightLanes?.fresh).toBeLessThan(120_000);
});
