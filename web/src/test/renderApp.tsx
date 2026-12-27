import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router';
import { AppRoutes, type Pages } from '../app/App';
import { NewReplayPage } from '../new-replay/NewReplayPage';
import { ReplayPage } from '../replay/ReplayPage';
import { ReplaysPage } from '../replays/ReplaysPage';
import { ServicePage } from '../service/ServicePage';

/** The pages already at hand, so that a test sees a page the moment it is opened. */
const pagesAtHand: Pages = {
  Replays: ReplaysPage,
  NewReplay: NewReplayPage,
  Replay: ReplayPage,
  Service: ServicePage,
};

function Address() {
  const { pathname, search } = useLocation();
  return <output aria-label="Address">{pathname + search}</output>;
}

/** Opens the app at a path, as a browser would, with a user to act on it. */
export function renderApp(
  path: string,
  pages: Partial<Pages> = {},
): { user: UserEvent; address: () => string } {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes pages={{ ...pagesAtHand, ...pages }} />
        <Address />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return {
    user: userEvent.setup(),
    address: () => screen.getByRole('status', { name: 'Address' }).textContent,
  };
}
