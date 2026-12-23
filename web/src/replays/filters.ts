import { hasEnded, type ReplaySummary } from '../api/replays';

export const STATUS_FILTERS = ['all', 'not-finished', 'done', 'failed', 'stopped'] as const;

export type StatusFilter = (typeof STATUS_FILTERS)[number];

export const isStatusFilter = (text: string): text is StatusFilter =>
  (STATUS_FILTERS as readonly string[]).includes(text);

export type ReplayFilters = {
  status: StatusFilter;
  /** One handler, or the empty text for every handler. */
  handler: string;
  /** Part of an id, a handler or a commit. */
  q: string;
};

function hasStatus(replay: ReplaySummary, status: StatusFilter): boolean {
  if (status === 'all') return true;
  if (status === 'not-finished') return !hasEnded(replay.status);
  return replay.status === status;
}

function isFound(replay: ReplaySummary, { handler, q }: Omit<ReplayFilters, 'status'>): boolean {
  const sought = q.trim().toLowerCase();
  return (
    (handler === '' || replay.handler === handler) &&
    [replay.id, replay.handler, replay.image.commit].some((text) =>
      text.toLowerCase().includes(sought),
    )
  );
}

export const filterReplays = (replays: ReplaySummary[], filters: ReplayFilters) =>
  replays.filter((replay) => isFound(replay, filters) && hasStatus(replay, filters.status));

/** How many replays each status tab would show under the handler and search in force. */
export function countByStatus(
  replays: ReplaySummary[],
  filters: Omit<ReplayFilters, 'status'>,
): Record<StatusFilter, number> {
  const found = replays.filter((replay) => isFound(replay, filters));
  const count = (status: StatusFilter) =>
    found.filter((replay) => hasStatus(replay, status)).length;
  return {
    all: count('all'),
    'not-finished': count('not-finished'),
    done: count('done'),
    failed: count('failed'),
    stopped: count('stopped'),
  };
}

export const handlersOf = (replays: ReplaySummary[]) =>
  [...new Set(replays.map((replay) => replay.handler))].sort();

/** The rows of one page, and the page itself pulled back into range when the list got shorter. */
export function pageOf<Row>(
  rows: Row[],
  page: number,
  pageSize: number,
): { page: number; rows: Row[] } {
  const lastPage = Math.max(1, Math.ceil(rows.length / pageSize));
  const inRange = Math.min(Math.max(1, Number.isInteger(page) ? page : 1), lastPage);
  return { page: inRange, rows: rows.slice((inRange - 1) * pageSize, inRange * pageSize) };
}
