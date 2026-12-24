import { expect, test } from '@playwright/test';
import { threeDays } from '../src/data';
import { plantedOutcomes, plantedRuns, reportedOutcomes, tags } from '../src/planted';
import { replayed } from '../src/replays';
import { inService, toolServices } from '../src/stack/compose';
import { tool1 } from '../src/tools';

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

/** The resident memory of the tool's own process in each instance, in MiB. The replay JVM is another process. */
function toolMemory(): Promise<number[]> {
  return Promise.all(
    toolServices.map(async (service) => {
      const status = await inService(service, ['grep', 'VmRSS', '/proc/1/status']);
      return Number(/(\d+) kB/.exec(status)?.[1]) / 1024;
    }),
  );
}

/** Replays the three days and reads the memory of both tool processes over and over for as long as that takes. */
async function memoryWhileReplaying(): Promise<number[][]> {
  const replayEnded = replayed(tool1, threeDayReplay, replayDeadlineMillis).then(() => null);
  const samples: number[][] = [];
  for (;;) {
    const sample = await Promise.race([replayEnded, toolMemory()]);
    if (sample === null) break;
    samples.push(sample);
  }
  return toolServices.map((_, instance) => samples.map((sample) => sample[instance] ?? 0));
}

const median = (values: number[]) =>
  values.toSorted((one, other) => one - other)[Math.floor(values.length / 2)] ?? 0;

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
 * MiB from one replay to the next: over six replays in a row the median stayed between 423 and 457 MiB. The test
 * therefore allows the third replay a fifth more than the first, and holds every sample under what the JVM's
 * settings allow. A tool that kept the stored runs of every hour it saved would not get this far: 10,000 runs an
 * hour over 216 hours do not fit its heap, and it exits when the heap is full.
 */
test('replaying the three days three more times does not grow the memory of either tool process', async () => {
  const replays = [
    await memoryWhileReplaying(),
    await memoryWhileReplaying(),
    await memoryWhileReplaying(),
  ];

  // What a JVM holds beside its heap (code, metaspace, threads) is allowed half as much again.
  const memoryBoundMiB = (await toolHeapMiB()) * 1.5;

  toolServices.forEach((service, instance) => {
    const medians = replays.map((memory) => median(memory[instance] ?? []));
    const peak = Math.max(...replays.flatMap((memory) => memory[instance] ?? []));
    console.log(
      `${service}: median ${medians.map((mib) => mib.toFixed(0)).join(', ')} MiB over the three replays, peak ${peak.toFixed(0)} MiB`,
    );
    expect(medians[2]).toBeLessThan((medians[0] ?? 0) * 1.2);
    expect(peak).toBeLessThan(memoryBoundMiB);
  });
});
