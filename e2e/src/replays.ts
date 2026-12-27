import {
  hasEnded,
  type AttemptTimings,
  type ReplayDetail,
  type ReplayTimings,
} from '../../web/src/api/replays';
import type { Report } from '../../web/src/api/report';
import type { StartReplay, ToolApi } from './api/toolApi';
import { threeDays } from './data';
import { tags } from './planted';
import { until } from './until';

export type EndedReplay = ReplayDetail & { report: Report };

/**
 * 72 hours, 1.7 million runs. Started on tool-1, so at one lane, the two instances need well over ten seconds for
 * them: time to stop the replay, kill an instance or look at the replay JVMs while hours are in flight.
 */
export const threeDayReplay: StartReplay = {
  image: tags.v2,
  handler: 'allocate-order',
  from: threeDays.from,
  to: threeDays.to,
};

/** Waits until the replay has ended and its report is stored. A stopped replay gets its report a moment after it stops. */
export async function ended(
  tool: ToolApi,
  id: string,
  withinMillis = 120_000,
): Promise<EndedReplay> {
  const { report, ...detail } = await until(
    `the end of replay ${id}`,
    withinMillis,
    () => tool.replay(id),
    ({ replay }) => hasEnded(replay),
  );
  if (report === undefined) throw new Error(`replay ${id} ended without a report`);
  return { ...detail, report };
}

export async function replayed(
  tool: ToolApi,
  request: StartReplay,
  withinMillis?: number,
): Promise<EndedReplay> {
  return ended(tool, await tool.startReplay(request), withinMillis);
}

/** Stops a replay, if it still runs, and waits for its end: the next test must not share the stack with it. */
export async function stopped(tool: ToolApi, id: string): Promise<EndedReplay> {
  await tool.stopReplay(id);
  return ended(tool, id);
}

/** Waits for something only a running replay shows, and fails at once when the replay ends without having shown it. */
export function whileRunning(
  awaited: string,
  tool: ToolApi,
  id: string,
  reached: (timings: ReplayTimings) => boolean,
): Promise<ReplayTimings> {
  return until(
    awaited,
    60_000,
    async () => {
      const { replay } = await tool.replay(id);
      const timings = await tool.timings(id);
      if (hasEnded(replay)) throw new Error(`replay ${id} ended before ${awaited}`);
      return timings;
    },
    reached,
  );
}

export const attemptsOf = (timings: ReplayTimings): AttemptTimings[] =>
  timings.hours.flatMap((hour) => hour.attempts);

export const inFlight = (timings: ReplayTimings): AttemptTimings[] =>
  attemptsOf(timings).filter((attempt) => attempt.cause === undefined);

const instancesOf = (attempts: AttemptTimings[]): Set<string> =>
  new Set(attempts.map((attempt) => attempt.instance));

/** The instances that hold an hour of the replay right now. */
export const instancesInFlight = (timings: ReplayTimings): Set<string> =>
  instancesOf(inFlight(timings));

/** The instances that have saved an hour of the replay: the replay JVM each of them runs is this replay's. */
export const instancesThatSaved = (timings: ReplayTimings): Set<string> =>
  instancesOf(attemptsOf(timings).filter((attempt) => attempt.cause === 'saved'));
