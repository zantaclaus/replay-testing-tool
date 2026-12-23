import type { ReplaySummary } from '../api/replays';
import { paths } from '../app/paths';
import { parseHour, type Hour } from '../time/hour';

/** What "Replay again" carries to the New replay form, in the search parameters of its URL. */
export type Prefill = {
  image?: string;
  handler?: string;
  from?: Hour;
  /** The last hour replayed. */
  to?: Hour;
  lanes?: string;
  /** The id of the replay this one repeats. */
  again?: string;
};

/** The New replay form filled from a replay. Coverage is not carried: a repeat always measures it. */
export function replayAgainPath(replay: ReplaySummary): string {
  const search = new URLSearchParams({
    image: replay.image.commit,
    handler: replay.handler,
    from: replay.from,
    to: replay.to,
    lanes: String(replay.lanes),
    again: replay.id,
  });
  return `${paths.newReplay}?${search.toString()}`;
}

export function readPrefill(search: URLSearchParams): Prefill {
  const text = (key: string) => search.get(key) ?? undefined;
  return {
    image: text('image'),
    handler: text('handler'),
    from: parseHour(search.get('from')),
    to: parseHour(search.get('to')),
    lanes: text('lanes'),
    again: text('again'),
  };
}
