import { queryOptions } from '@tanstack/react-query';
import { getImage, listImages } from './images';
import {
  getReplay,
  getReplayTimings,
  getSourceText,
  hasEnded,
  listReplays,
  type ReplayDetail,
  type ReplaySummary,
} from './replays';
import { getServiceReadiness } from './service';
import { listSpeedTests, type SpeedTest } from './speedTests';

const LIVE_POLL_MILLIS = 3_000;
const READINESS_POLL_MILLIS = 30_000;

const pollWhile = (live: boolean | undefined) => (live ? LIVE_POLL_MILLIS : false);

/** How often to ask again, in milliseconds, or `false` once nothing on the page can change. */
export const pollOf = {
  replays: (list?: { replays: ReplaySummary[] }) =>
    pollWhile(list?.replays.some((replay) => !hasEnded(replay.status))),
  replay: (detail?: ReplayDetail) => pollWhile(detail && !hasEnded(detail.replay.status)),
  speedTests: (list?: { speedTests: SpeedTest[] }) =>
    pollWhile(list?.speedTests.some((test) => test.status === 'running')),
};

export const replaysQuery = queryOptions({
  queryKey: ['replays'],
  queryFn: listReplays,
  refetchInterval: ({ state }) => pollOf.replays(state.data),
});

export const replayQuery = (id: string) =>
  queryOptions({
    queryKey: ['replays', id],
    queryFn: () => getReplay(id),
    refetchInterval: ({ state }) => pollOf.replay(state.data),
  });

/** Where the time of each attempt went. Asked for once the replay has ended, so it does not poll. */
export const replayTimingsQuery = (id: string) =>
  queryOptions({
    queryKey: ['replays', id, 'timings'],
    queryFn: () => getReplayTimings(id),
  });

/** The kept text of one measured file. It belongs to the image, so it never changes. */
export const sourceTextQuery = (id: string, path: string) =>
  queryOptions({
    queryKey: ['replays', id, 'source', path],
    queryFn: () => getSourceText(id, path),
    staleTime: Infinity,
  });

export const imagesQuery = queryOptions({ queryKey: ['images'], queryFn: listImages });

export const imageQuery = (reference: string) =>
  queryOptions({
    queryKey: ['images', reference],
    queryFn: () => getImage(reference),
    retry: false,
  });

export const serviceReadinessQuery = queryOptions({
  queryKey: ['service', 'readiness'],
  queryFn: getServiceReadiness,
  refetchInterval: READINESS_POLL_MILLIS,
});

export const speedTestsQuery = queryOptions({
  queryKey: ['pull-tests'],
  queryFn: listSpeedTests,
  refetchInterval: ({ state }) => pollOf.speedTests(state.data),
});
