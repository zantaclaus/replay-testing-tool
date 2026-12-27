import { useQuery } from '@tanstack/react-query';
import { Suspense, useCallback, useEffect } from 'react';
import { Outlet, useLocation, useMatch, useNavigate } from 'react-router';
import { replaysQuery, serviceReadinessQuery } from '../api/queries';
import { Sidebar } from '../design/Sidebar';
import { Topbar } from '../design/Topbar';
import { sidebarReplays } from '../replays/sidebarReplays';
import { serviceState } from '../service/serviceState';
import { useTheme } from '../theme/theme';
import { PageBoundary } from './PageBoundary';
import { PageSkeleton } from './PageSkeleton';
import { paths } from './paths';
import styles from './Shell.module.css';

/** The frame of every page: navigation on the left, the top bar, and the page itself. */
export function Shell() {
  const replays = useQuery(replaysQuery);
  const readiness = useQuery(serviceReadinessQuery);
  const service = serviceState(readiness);
  const replayOnScreen = useMatch('/replays/:id/:tab')?.params.id;
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const [theme, toggleTheme] = useTheme();

  const searchReplays = useCallback(() => {
    void navigate(paths.replays, { state: { focusSearch: true } });
  }, [navigate]);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'k' || !(event.metaKey || event.ctrlKey)) return;
      event.preventDefault();
      searchReplays();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [searchReplays]);

  return (
    <div className={styles.shell}>
      <Sidebar
        links={paths}
        replays={replays.data && sidebarReplays(replays.data.replays)}
        replaysFailed={replays.isError}
        serviceTone={service?.tone}
        currentReplayId={replayOnScreen}
      />
      <div className={styles.content}>
        <Topbar
          onSearch={searchReplays}
          theme={theme}
          onToggleTheme={toggleTheme}
          service={service}
        />
        <main className={styles.main}>
          <PageBoundary path={pathname}>
            <Suspense fallback={<PageSkeleton />}>
              <Outlet />
            </Suspense>
          </PageBoundary>
        </main>
      </div>
    </div>
  );
}
