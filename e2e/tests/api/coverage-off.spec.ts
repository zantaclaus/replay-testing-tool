import { expect, test } from '@playwright/test';
import { cleanHours } from '../../src/data';
import { mainClassOf, runningJvms } from '../../src/jvms';
import { tags } from '../../src/planted';
import {
  instancesThatSaved,
  replayed,
  stopped,
  threeDayReplay,
  whileRunning,
} from '../../src/replays';
import { tool1 } from '../../src/tools';

/** For each of the two replay JVMs of a running replay, whether it runs with the coverage agent. */
async function agentInReplayJvms(coverage: boolean): Promise<boolean[]> {
  const id = await tool1.startReplay({ ...threeDayReplay, coverage });
  try {
    await whileRunning(
      'an hour saved by each instance',
      tool1,
      id,
      (timings) => instancesThatSaved(timings).size === 2,
    );
    const replayJvms = (await runningJvms()).filter(
      (jvm) => mainClassOf(jvm) === 'replay.engine.Main',
    );
    return replayJvms.map((jvm) =>
      jvm.commandLine.some((argument) => /^-javaagent:.*jacoco/i.test(argument)),
    );
  } finally {
    await stopped(tool1, id);
  }
}

test('a replay without coverage says Coverage off', async () => {
  const { replay, report } = await replayed(tool1, {
    image: tags.v1,
    handler: 'allocate-order',
    ...cleanHours,
    coverage: false,
  });

  expect(replay.status).toBe('done');
  expect(report.coverage).toEqual({ status: 'off' });
});

// That it is faster for it is a measurement: the bench replays the busiest hour both ways.
test('only a replay with coverage runs the handler under the coverage agent', async () => {
  const withoutCoverage = await agentInReplayJvms(false);
  const withCoverage = await agentInReplayJvms(true);

  expect(withoutCoverage).toEqual([false, false]);
  expect(withCoverage).toEqual([true, true]);
});
