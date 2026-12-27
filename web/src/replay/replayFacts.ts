import { isLive, type ReplaySummary } from '../api/replays';
import { durationLabel } from '../time/duration';
import { hourRangeLabel, hoursReplayed, HOUR_ZONE } from '../time/hour';
import { localDate, localTime } from '../time/instant';

/** One fact of the line under a replay's name: a value with the words around it. */
export type ReplayFact =
  | { before?: string; value: string; after?: string }
  /** Still counting: the page shows the time since `since`. */
  | { before: string; since: Date };

const moment = (instant: Date, timeZone?: string) =>
  `${localDate(instant, timeZone)}, ${localTime(instant, { timeZone })}`;

/** `timeZone` is the reader's own unless a test says otherwise. */
export function replayFacts(replay: ReplaySummary, timeZone?: string): ReplayFact[] {
  const hours = hoursReplayed(replay.from, replay.to);
  const { startedAt, requestedAt } = replay;
  return [
    { value: hourRangeLabel(replay.from, replay.to), after: HOUR_ZONE },
    { value: String(hours), after: hours === 1 ? 'hour' : 'hours' },
    { value: String(replay.lanes), after: replay.lanes === 1 ? 'lane' : 'lanes' },
    ...(replay.coverage ? [] : [{ value: 'Coverage off' }]),
    startedAt
      ? { before: 'Started', value: moment(startedAt, timeZone) }
      : { before: 'Requested', value: moment(requestedAt, timeZone) },
    ...elapsed(replay),
  ];
}

function elapsed(replay: ReplaySummary): ReplayFact[] {
  const { startedAt, finishedAt, requestedAt } = replay;
  if (finishedAt)
    return startedAt
      ? [{ before: 'Took', value: durationLabel(finishedAt.getTime() - startedAt.getTime()) }]
      : [];
  // Stopped, and waiting for its report: nothing runs, and its end is not known yet.
  if (!isLive(replay)) return [];
  return [
    startedAt
      ? { before: 'Running for', since: startedAt }
      : { before: 'Waiting for', since: requestedAt },
  ];
}
