import { expect, test } from '@playwright/test';
import { busyHours } from '../../src/data';
import { tags } from '../../src/planted';
import { replayed, replayMillis, type EndedReplay } from '../../src/replays';
import { tool1 } from '../../src/tools';

const hours = { image: tags.v1, handler: 'allocate-order', from: busyHours.from, to: busyHours.to };

test('a replay without coverage says Coverage off and is not ready to sign off', async () => {
  const { replay, report } = await replayed(tool1, { ...hours, to: hours.from, coverage: false });

  expect(replay.status).toBe('done');
  expect(report.coverage).toEqual({ status: 'off' });
  expect(report.signOff.ready).toBe(false);
  expect(report.signOff.checks.filter((check) => !check.passed).map(({ check }) => check)).toEqual([
    'coverage measured',
    'coverage gaps',
  ]);
});

/**
 * Compares the time the hours spent replaying runs, from the timings, so that claims, JVM starts and saves are not in
 * it. JaCoCo only slows the handler's own classes, and the sample handler is small next to the decoding and comparing
 * around it: over these twelve hours at four lanes coverage costs 7% to 11%, not the 40% of a production handler. So
 * the test asserts the direction and no ratio. Anything else the machine does only ever adds time, which is why each
 * side is replayed twice and its faster replay counts.
 */
test('a replay without coverage spends less time replaying than the same replay with coverage', async () => {
  const fastestOf = async (coverage: boolean, replays: number): Promise<number> => {
    const times: number[] = [];
    for (let replay = 0; replay < replays; replay++) {
      const ended: EndedReplay = await replayed(tool1, { ...hours, lanes: 4, coverage });
      expect(ended.replay.hours.finished).toBe(ended.replay.hours.total);
      times.push(replayMillis(await tool1.timings(ended.replay.id)));
    }
    return Math.min(...times);
  };

  const withCoverage = await fastestOf(true, 2);
  const withoutCoverage = await fastestOf(false, 2);

  expect(withoutCoverage).toBeLessThan(withCoverage);
});
