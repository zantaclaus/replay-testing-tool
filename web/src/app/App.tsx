import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'motion/react';
import { Fragment, lazy, useState, type ComponentType, type ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation, useParams } from 'react-router';
import { UnreachableError } from '../api/http';
import { NotFoundPage } from './NotFoundPage';
import { paths } from './paths';
import { Shell } from './Shell';

const RETRIES = 2;

/** An answer from the tool is final; only a request that got no answer is worth another try. */
export const newQueryClient = () =>
  new QueryClient({
    defaultOptions: {
      queries: {
        retry: (failures, error) => error instanceof UnreachableError && failures < RETRIES,
        refetchOnWindowFocus: false,
      },
    },
  });

export type Pages = Record<'Replays' | 'NewReplay' | 'Replay' | 'Service', ComponentType>;

/** Each page is fetched when it is first opened, so the first one on screen does not wait for the rest. */
const pagesOnDemand: Pages = {
  Replays: lazy(() => import('../replays/ReplaysPage').then((m) => ({ default: m.ReplaysPage }))),
  NewReplay: lazy(() =>
    import('../new-replay/NewReplayPage').then((m) => ({ default: m.NewReplayPage })),
  ),
  Replay: lazy(() => import('../replay/ReplayPage').then((m) => ({ default: m.ReplayPage }))),
  Service: lazy(() => import('../service/ServicePage').then((m) => ({ default: m.ServicePage }))),
};

/** Starts the page of a replay afresh for another replay, so that nothing of the one before stays on it. */
function PerReplay({ children }: { children: ReactNode }) {
  const { id } = useParams();
  return <Fragment key={id}>{children}</Fragment>;
}

/** Starts a form afresh when its address fills it in another way. */
function PerSearch({ children }: { children: ReactNode }) {
  const { search } = useLocation();
  return <Fragment key={search}>{children}</Fragment>;
}

/** Which page each address opens. The routes do not care how the code of a page arrives. */
export function AppRoutes({ pages }: { pages: Pages }) {
  return (
    <Routes>
      <Route element={<Shell />}>
        <Route index element={<Navigate to={paths.replays} replace />} />
        <Route path="replays" element={<pages.Replays />} />
        <Route
          path="replays/new"
          element={
            <PerSearch>
              <pages.NewReplay />
            </PerSearch>
          }
        />
        <Route path="replays/:id" element={<Navigate to="overview" replace />} />
        <Route
          path="replays/:id/:tab"
          element={
            <PerReplay>
              <pages.Replay />
            </PerReplay>
          }
        />
        <Route path="service" element={<pages.Service />} />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  );
}

export function App() {
  const [queryClient] = useState(newQueryClient);
  return (
    <QueryClientProvider client={queryClient}>
      <MotionConfig reducedMotion="user">
        <BrowserRouter>
          <AppRoutes pages={pagesOnDemand} />
        </BrowserRouter>
      </MotionConfig>
    </QueryClientProvider>
  );
}
