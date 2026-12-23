import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { useLocation } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { replaysQuery } from '../api/queries';
import { hasEnded, stopReplay, type ReplaySummary } from '../api/replays';
import { paths } from '../app/paths';
import { ButtonLink } from '../design/Button';
import { Card } from '../design/Card';
import { PlusIcon, SearchIcon } from '../design/icons';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { Pagination } from '../design/Pagination';
import { SelectField } from '../design/SelectField';
import { TextField } from '../design/TextField';
import { useNow } from '../time/useNow';
import { counted } from '../words';
import { countByStatus, filterReplays, handlersOf, pageOf } from './filters';
import { replayRow } from './replayRow';
import styles from './ReplaysPage.module.css';
import { ReplaysTable } from './ReplaysTable';
import { StatusTabs } from './StatusTabs';
import { useReplayFilters } from './useReplayFilters';
import { VerdictLegend } from './VerdictLegend';

const PAGE_SIZE = 10;

export function ReplaysPage() {
  const { data, error } = useQuery(replaysQuery);
  const { filters, page, change } = useReplayFilters();
  const now = useNow();
  const search = useSearchFocus();

  const queryClient = useQueryClient();
  const stop = useMutation({
    mutationFn: stopReplay,
    onSettled: () => queryClient.invalidateQueries({ queryKey: replaysQuery.queryKey }),
  });

  const replays = data?.replays;
  const found = replays && filterReplays(replays, filters);
  const shown = found && pageOf(found, page, PAGE_SIZE);

  return (
    <Page>
      <PageHeader
        title="Replays"
        lead={replays && leadOf(replays)}
        actions={
          <ButtonLink to={paths.newReplay}>
            <PlusIcon />
            New replay
          </ButtonLink>
        }
      />
      <Card flush aria-label="Replays">
        <StatusTabs current={filters.status} counts={replays && countByStatus(replays, filters)} />
        <div className={styles.toolbar}>
          <SelectField
            id="handler-filter"
            label="Handler"
            className={styles.handler}
            value={filters.handler}
            onChange={(event) => {
              change({ handler: event.target.value });
            }}
          >
            <option value="">All handlers</option>
            {handlersOf(replays ?? []).map((handler) => (
              <option key={handler}>{handler}</option>
            ))}
          </SelectField>
          <TextField
            ref={search}
            id="replay-search"
            type="search"
            label="Search replays"
            placeholder="Search id, handler or commit..."
            className={styles.search}
            leading={<SearchIcon size={18} />}
            value={filters.q}
            onChange={(event) => {
              change({ q: event.target.value });
            }}
          />
        </div>
        {error && (
          <div className={styles.notice}>
            <Notice tone="bad">{errorMessage(error)}</Notice>
          </div>
        )}
        {stop.error && (
          <div className={styles.notice}>
            <Notice tone="bad">Could not stop the replay. {errorMessage(stop.error)}</Notice>
          </div>
        )}
        <ReplaysTable
          rows={shown?.rows.map((replay) => replayRow(replay, now))}
          pageSize={PAGE_SIZE}
          onStop={stop.mutate}
        />
        {shown && found.length > 0 && (
          <Pagination
            page={shown.page}
            pageSize={PAGE_SIZE}
            total={found.length}
            onPage={(next) => {
              change({ page: next });
            }}
          />
        )}
      </Card>
      <footer className={styles.footer}>
        <span>Filters and search look at the latest 100 replays.</span>
        <VerdictLegend />
      </footer>
    </Page>
  );
}

function leadOf(replays: ReplaySummary[]): string {
  const latest = `The ${counted(replays.length, 'latest replay')}, newest first.`;
  const notFinished = replays.filter((replay) => !hasEnded(replay.status)).length;
  return notFinished === 0
    ? latest
    : `${latest} The list updates every 3 s while ${notFinished} ${notFinished === 1 ? 'is' : 'are'} not finished.`;
}

/** Focuses the search field when the page was opened by "Search replays" in the top bar. */
function useSearchFocus() {
  const field = useRef<HTMLInputElement>(null);
  const location = useLocation();
  useEffect(() => {
    if ((location.state as { focusSearch?: boolean } | null)?.focusSearch) field.current?.focus();
  }, [location]);
  return field;
}
