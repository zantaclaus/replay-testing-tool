import { expect, test } from '@playwright/test';
import { threeDays } from '../src/data';
import { plantedOutcomes, plantedRuns, reportedOutcomes, tags } from '../src/planted';
import { replayed } from '../src/replays';
import { inService } from '../src/stack/compose';
import { tool1, tool2 } from '../src/tools';

const threeDayReplay = {
  image: tags.v2,
  handler: 'allocate-order',
  from: threeDays.from,
  to: threeDays.to,
};
const replayDeadlineMillis = 25 * 60_000;

/** The heap the tool's image gives its JVM, in MiB: the default of the setting TOOL_JVM_HEAP. */
async function toolHeapMiB(): Promise<number> {
  const heap = (await inService('tool-1', ['printenv', 'TOOL_JVM_HEAP'])).trim();
  const mib = /^(\d+)m$/.exec(heap)?.[1];
  if (mib === undefined)
    throw new Error(`TOOL_JVM_HEAP is ${heap}, not a number of MiB such as 512m`);
  return Number(mib);
}

const instances = [
  { service: 'tool-1', api: tool1 },
  { service: 'tool-2', api: tool2 },
] as const;

interface Memory {
  /** What the process has taken from the system. */
  residentMiB: number;
  /** What its heap holds, garbage included: only the lowest reading of many is near what the tool still needs. */
  heapUsedMiB: number;
}

/** The memory of the tool's own process in each instance. The replay JVM is another process. */
function toolMemory(): Promise<Memory[]> {
  return Promise.all(
    instances.map(async ({ service, api }) => {
      const status = await inService(service, ['grep', 'VmRSS', '/proc/1/status']);
      const { memory } = await api.serviceReadiness();
      return {
        residentMiB: Number(/(\d+) kB/.exec(status)?.[1]) / 1024,
        heapUsedMiB: memory.heapUsedBytes / 1024 ** 2,
      };
    }),
  );
}

/** Replays the three days and reads the memory of both tool processes over and over for as long as that takes. */
async function memoryWhileReplaying(): Promise<Memory[][]> {
  const replayEnded = replayed(tool1, threeDayReplay, replayDeadlineMillis).then(() => null);
  const samples: Memory[][] = [];
  for (;;) {
    const sample = await Promise.race([replayEnded, toolMemory()]);
    if (sample === null) break;
    samples.push(sample);
  }
  return instances.map((_, instance) => samples.flatMap((sample) => sample[instance] ?? []));
}

const median = (values: number[]) =>
  values.toSorted((one, other) => one - other)[Math.floor(values.length / 2)] ?? 0;
const whole = (values: number[]) => values.map((mib) => mib.toFixed(0)).join(', ');

test('a three-day replay at 50,000 runs in a busy hour finishes with every hour counted once', async () => {
  const { replay, report } = await replayed(tool1, threeDayReplay, replayDeadlineMillis);

  const timings = await tool1.timings(replay.id);
  const savedPerHour = timings.hours.map(
    (hour) => hour.attempts.filter((attempt) => attempt.cause === 'saved').length,
  );
  expect(replay.status).toBe('done');
  expect(replay.hours.finished).toBe(72);
  expect(savedPerHour).toEqual(timings.hours.map(() => 1));
  expect(report.totals.runs).toBe(plantedRuns(threeDays, threeDays));
  expect(reportedOutcomes(report)).toEqual(plantedOutcomes(threeDays, 'v2', threeDays));
});

/**
 * Resident memory is what the JVM has taken from the system, not what it still needs, so it moves by some tens of
 * MiB from one replay to the next. The test therefore allows the third replay a fifth more than the first, and holds
 * every sample under what the JVM's settings allow. The lowest heap in use is printed for docs/measurements.md and
 * not asserted: it is read between collections. A tool that kept the stored runs of every hour it saved would not
 * get this far: 10,000 runs an hour over 216 hours do not fit its heap, and it exits when the heap is full.
 */
test('replaying the three days three more times does not grow the memory of either tool process', async () => {
  const replays = [
    await memoryWhileReplaying(),
    await memoryWhileReplaying(),
    await memoryWhileReplaying(),
  ];

  // What a JVM holds beside its heap (code, metaspace, threads) is allowed half as much again.
  const memoryBoundMiB = (await toolHeapMiB()) * 1.5;

  instances.forEach(({ service }, instance) => {
    const resident = replays.map((memory) => (memory[instance] ?? []).map((at) => at.residentMiB));
    const heapUsed = replays.map((memory) => (memory[instance] ?? []).map((at) => at.heapUsedMiB));
    const medians = resident.map(median);
    const peak = Math.max(...resident.flat());
    console.log(
      `${service}: resident median ${whole(medians)} MiB over the three replays, peak ${peak.toFixed(0)} MiB; ` +
        `lowest heap used ${whole(heapUsed.map((used) => Math.min(...used)))} MiB`,
    );
    expect(medians[2]).toBeLessThan((medians[0] ?? 0) * 1.2);
    expect(peak).toBeLessThan(memoryBoundMiB);
  });
});
