import type { ReplaySummary } from '../api/replays';
import type { Tone } from '../design/tone';
import { hourRangeLabel, hoursReplayed } from '../time/hour';
import { replayAgainPath } from '../new-replay/prefill';
import { ago, localDate, localTime } from '../time/instant';
import { counted, short } from '../words';
import { replayResult, type ReplayResult } from './replayResult';
import { replayState, type ReplayState } from './replayState';

export type ReplayRow = {
  id: string;
  shortId: string;
  handler: string;
  initials: string;
  /** The colour of the square with the initials; the same handler always has the same one. */
  tone: Tone;
  commit: string;
  /** `24 hours` */
  hours: string;
  /** `8 Dec 00:00 - 9 Dec 00:00`, in Asia/Bangkok. */
  range: string;
  state: ReplayState;
  result: ReplayResult;
  /** Two lines: `13 Dec 2026` over `01:58, 17 min ago`, or `Not started` over `Requested 2 min ago`. */
  started: [string, string];
  /** The New replay form, filled from this replay. */
  replayAgain: string;
};

/** One line of the Replays list. `timeZone` is the reader's own unless a test says otherwise. */
export function replayRow(replay: ReplaySummary, now: Date, timeZone?: string): ReplayRow {
  return {
    id: replay.id,
    shortId: short(replay.id),
    handler: replay.handler,
    initials: initialsOf(replay.handler),
    tone: toneOf(replay.handler),
    commit: short(replay.image.commit),
    hours: counted(hoursReplayed(replay.from, replay.to), 'hour'),
    range: hourRangeLabel(replay.from, replay.to),
    state: replayState(replay),
    result: replayResult(replay),
    started: replay.startedAt
      ? [
          localDate(replay.startedAt, timeZone),
          `${localTime(replay.startedAt, { timeZone })}, ${ago(replay.startedAt, now)}`,
        ]
      : ['Not started', `Requested ${ago(replay.requestedAt, now)}`],
    replayAgain: replayAgainPath(replay),
  };
}

/** `allocate-order` and `AllocateOrder` are both `AO`. */
export function initialsOf(handler: string): string {
  const words = handler.split(/[^A-Za-z0-9]+|(?<=[a-z0-9])(?=[A-Z])/).filter(Boolean);
  const letters =
    words.length > 1 ? words.slice(0, 2).map((word) => word.charAt(0)) : [handler.slice(0, 2)];
  return letters.join('').toUpperCase();
}

const TONES: Tone[] = ['green', 'purple', 'info', 'warn', 'red', 'grey'];

function toneOf(handler: string): Tone {
  let sum = 0;
  for (let index = 0; index < handler.length; index++) sum += handler.charCodeAt(index);
  return TONES[sum % TONES.length] ?? 'grey';
}
