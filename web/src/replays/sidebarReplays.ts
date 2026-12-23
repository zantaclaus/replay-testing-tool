import type { ReplaySummary } from '../api/replays';
import { paths } from '../app/paths';
import type { SidebarReplay } from '../design/Sidebar';
import { hoursReplayed } from '../time/hour';
import { short } from '../words';
import { replayStateInShort } from './replayState';

const LATEST = 8;

/** The newest replays as the sidebar lists them, and how many there are in all. */
export function sidebarReplays(replays: ReplaySummary[]): {
  total: number;
  latest: SidebarReplay[];
} {
  return {
    total: replays.length,
    latest: replays.slice(0, LATEST).map((replay) => ({
      id: replay.id,
      to: paths.replay(replay.id),
      handler: replay.handler,
      commit: short(replay.image.commit),
      hours: `${hoursReplayed(replay.from, replay.to)} h`,
      state: replayStateInShort(replay),
    })),
  };
}
