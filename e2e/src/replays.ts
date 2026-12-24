import type { ToolApi } from './api/toolApi';
import type { Attempt, ReplayDetail, ReplayTimings, Report, StartReplay } from './api/types';
import { until } from './until';

export type EndedReplay = ReplayDetail & { report: Report };

const hasEnded = (detail: ReplayDetail): detail is EndedReplay =>
  ['done', 'failed', 'stopped'].includes(detail.replay.status) && detail.report !== undefined;

/** Waits until the replay has ended and its report is stored. A stopped replay gets its report a moment after it stops. */
export async function ended(
  tool: ToolApi,
  id: string,
  withinMillis = 120_000,
): Promise<EndedReplay> {
  const detail = await until(
    `the end of replay ${id}`,
    withinMillis,
    () => tool.replay(id),
    hasEnded,
  );
  return detail as EndedReplay;
}

export async function replayed(
  tool: ToolApi,
  request: StartReplay,
  withinMillis?: number,
): Promise<EndedReplay> {
  return ended(tool, await tool.startReplay(request), withinMillis);
}

export const attemptsOf = (timings: ReplayTimings): Attempt[] =>
  timings.hours.flatMap((hour) => hour.attempts);

export const inFlight = (timings: ReplayTimings): Attempt[] =>
  attemptsOf(timings).filter((attempt) => attempt.cause === undefined);

/** The instances that hold an hour of the replay right now. */
export const instancesInFlight = (timings: ReplayTimings): Set<string> =>
  new Set(inFlight(timings).map((attempt) => attempt.instance));

/** The time the hours spent replaying runs: no claim, image pull, JVM start or save is in it. */
export const replayMillis = (timings: ReplayTimings): number =>
  attemptsOf(timings).reduce((sum, attempt) => sum + (attempt.replayMillis ?? 0), 0);
