import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'motion/react';
import { useState } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { ApiError } from '../api/http';
import { NewReplayPage } from '../new-replay/NewReplayPage';
import { ReplayPage } from '../replay/ReplayPage';
import { ReplaysPage } from '../replays/ReplaysPage';
import { ServicePage } from '../service/ServicePage';
import { NotFoundPage } from './NotFoundPage';
import { paths } from './paths';
import { Shell } from './Shell';

const RETRIES = 2;

/** An answer from the tool is final; only a request that got no answer is worth another try. */
export const newQueryClient = () =>
  new QueryClient({
    defaultOptions: {
      queries: {
        retry: (failures, error) => !(error instanceof ApiError) && failures < RETRIES,
        refetchOnWindowFocus: false,
      },
    },
  });

export function AppRoutes() {
  return (
    <Routes>
      <Route element={<Shell />}>
        <Route index element={<Navigate to={paths.replays} replace />} />
        <Route path="replays" element={<ReplaysPage />} />
        <Route path="replays/new" element={<NewReplayPage />} />
        <Route path="replays/:id" element={<Navigate to="overview" replace />} />
        <Route path="replays/:id/:tab" element={<ReplayPage />} />
        <Route path="service" element={<ServicePage />} />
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
          <AppRoutes />
        </BrowserRouter>
      </MotionConfig>
    </QueryClientProvider>
  );
}
