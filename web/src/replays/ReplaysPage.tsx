import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { replaysQuery } from '../api/queries';
import { isLive, stopReplay, type ReplaySummary } from '../api/replays';
import { paths } from '../app/paths';
import { ButtonLink } from '../design/Button';
import { Card } from '../design/Card';
import { PlusIcon } from '../design/icons';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { Pagination } from '../design/Pagination';
import { PickField } from '../design/PickField';
import { RetryNotice } from '../design/RetryNotice';
import { SearchField } from '../design/SearchField';
import { useNow } from '../time/useNow';
import { counted, short } from '../words';
import { countByStatus, filterReplays, handlersOf, pageOf } from './filters';
import { replayRow } from './replayRow';
import styles from './ReplaysPage.module.css';
import { ReplaysTable } from './ReplaysTable';
import { StatusTabs } from './StatusTabs';
import { StopQuestion } from './StopQuestion';
import { useReplayFilters } from './useReplayFilters';
import { VerdictLegend } from './VerdictLegend';

const PAGE_SIZE = 10;

export function ReplaysPage() {
  const { data, error, refetch } = useQuery(replaysQuery);
  const { filters, page, change } = useReplayFilters();
  const now = useNow();
  const search = useSearchFocus();

  const queryClient = useQueryClient();
  const stop = useMutation({
    mutationFn: stopReplay,
    onSettled: () => queryClient.invalidateQueries({ queryKey: replaysQuery.queryKey }),
  });
  const [askedToStop, setAskedToStop] = useState<string>();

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
      <Card flush aria-label="Replays" className={styles.card}>
        <StatusTabs current={filters.status} counts={replays && countByStatus(replays, filters)} />
        <div className={styles.toolbar}>
          <PickField
            id="handler-filter"
            label="Handler"
            searchLabel="Search handlers"
            className={styles.handler}
            options={[
              { value: '', label: 'All handlers' },
              ...handlersOf(replays ?? []).map((handler) => ({ value: handler, label: handler })),
            ]}
            value={filters.handler}
            onChange={(handler) => {
              change({ handler });
            }}
          />
          <SearchField
            ref={search}
            id="replay-search"
            label="Search replays"
            placeholder="Search id, handler or commit..."
            className={styles.search}
            value={filters.q}
            onSearch={(q) => {
              change({ q });
            }}
          />
        </div>
        {error && (
          <div className={styles.notice}>
            <RetryNotice onRetry={replays ? undefined : () => void refetch()}>
              {errorMessage(error)}
            </RetryNotice>
          </div>
        )}
        {stop.error && (
          <div className={styles.notice}>
            <Notice tone="bad">Could not stop the replay. {errorMessage(stop.error)}</Notice>
          </div>
        )}
        {(replays || !error) && (
          <ReplaysTable
            rows={shown?.rows.map((replay) => replayRow(replay, now))}
            pageSize={PAGE_SIZE}
            onStop={setAskedToStop}
          />
        )}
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
      {askedToStop && (
        <StopQuestion
          replay={`replay ${short(askedToStop)}`}
          onKeep={() => {
            setAskedToStop(undefined);
          }}
          onStop={() => {
            setAskedToStop(undefined);
            stop.mutate(askedToStop);
          }}
        />
      )}
      <footer className={styles.footer}>
        <span>
          {data?.more && 'Older replays are left out: filters and search look at the latest 100.'}
        </span>
        <VerdictLegend />
      </footer>
    </Page>
  );
}

function leadOf(replays: ReplaySummary[]): string {
  const latest = `The ${counted(replays.length, 'latest replay')}, newest first.`;
  const notFinished = replays.filter(isLive).length;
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
