import { hoursEnded, type ReplaySummary } from '../api/replays';
import { replayState } from '../replays/replayState';
import { counted } from '../words';

/** Where a replay stands as one line read aloud: it changes only when there is news. */
export function standingInWords(replay: ReplaySummary): string {
  const { label, detail } = replayState(replay);
  const { failed, total } = replay.hours;
  if (replay.status !== 'running') return detail ? `${label}: ${detail}` : label;
  const ended = `${label}: ${hoursEnded(replay)} of ${counted(total, 'hour')} ended`;
  return failed === 0 ? ended : `${ended}, ${failed} failed`;
}
