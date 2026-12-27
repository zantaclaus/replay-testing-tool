import { screen, within } from '@testing-library/react';
import { lazy } from 'react';
import { answer, fakeApi, sampleRoutes } from '../test/fakeApi';
import { sample } from '../test/contract';
import { renderApp } from '../test/renderApp';

const navigation = () => within(screen.getByRole('complementary', { name: 'Navigation' }));

it('marks the page on screen in the navigation', async () => {
  fakeApi();

  renderApp('/service');

  expect(navigation().getByRole('link', { name: /^Service/ })).toHaveAttribute(
    'aria-current',
    'page',
  );
  expect(await navigation().findByRole('link', { name: 'Replays 6' })).not.toHaveAttribute(
    'aria-current',
  );
});

it('lists the latest replays in the sidebar, each with where it stands', async () => {
  fakeApi();

  renderApp('/service');

  expect(await navigation().findByText('Queued, 3rd')).toBeVisible();
  expect(navigation().getByText('1/4 h')).toBeVisible();
  expect(navigation().getByText('Done')).toBeVisible();
  expect(navigation().getByText('96 Mismatch')).toBeVisible();
  expect(navigation().getByRole('link', { name: 'All 6 replays' })).toHaveAttribute(
    'href',
    '/replays',
  );
});

it('says in the sidebar that the replays could not be loaded, and does not say they are loading', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /replays': answer(500, { error: 'internal error' }) });

  renderApp('/service');

  expect(await navigation().findByText('The replays could not be loaded.')).toBeVisible();
  expect(navigation().queryByLabelText('Loading the latest replays')).not.toBeInTheDocument();
});

it('marks the replay on screen in the sidebar', async () => {
  fakeApi();

  renderApp('/replays/d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f/overview');

  const done = (await navigation().findByText('Done')).closest('a');
  expect(done).toHaveAttribute('aria-current', 'page');
});

it('switches between the light and the dark theme from the top bar', async () => {
  fakeApi();
  const { user } = renderApp('/service');

  await user.click(screen.getByRole('button', { name: 'Switch to dark theme' }));

  expect(document.documentElement).toHaveAttribute('data-theme', 'dark');
  await user.click(screen.getByRole('button', { name: 'Switch to light theme' }));
  expect(document.documentElement).toHaveAttribute('data-theme', 'light');
});

it('opens the Overview tab for a replay address without a tab', async () => {
  fakeApi();

  const { address } = renderApp('/replays/d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f');

  expect(await screen.findByRole('heading', { name: 'Replay d4e8f1a3' })).toBeVisible();
  expect(address()).toBe('/replays/d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f/overview');
});

it('says in the top bar that the service is slow when a dependency is', async () => {
  fakeApi();

  renderApp('/replays');

  expect(await screen.findByText('Service slow')).toBeVisible();
});

it('says in the top bar that the service is OK when every dependency is', async () => {
  const readiness = { ...(sample('service.readiness') as object), registry: 'ok' };
  fakeApi({ ...sampleRoutes(), 'GET /service/readiness': readiness });

  renderApp('/replays');

  expect(await screen.findByText('Service OK')).toBeVisible();
});

it('says in the top bar that the service is down when readiness cannot be asked', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /service/readiness': answer(503, { error: 'not ready' }) });

  renderApp('/replays');

  expect(await screen.findByText('Service down')).toBeVisible();
});

it('goes to the search of the Replays list from "Search replays" in the top bar', async () => {
  fakeApi();
  const { user, address } = renderApp('/service');

  await user.click(screen.getByRole('button', { name: /Search replays/ }));

  expect(address()).toBe('/replays');
  expect(screen.getByRole('searchbox', { name: 'Search replays' })).toHaveFocus();
});

it('says so when an address leads to no page', () => {
  fakeApi();

  renderApp('/nowhere');

  expect(screen.getByRole('heading', { name: 'No such page' })).toBeVisible();
});

it('holds the place of a page whose code is on its way', async () => {
  fakeApi();
  const never = new Promise<never>(() => undefined);

  renderApp('/service', { Service: lazy(() => never) });

  expect(await screen.findByRole('status', { name: 'Loading the page' })).toBeVisible();
  expect(navigation().getByRole('link', { name: /^Service/ })).toBeVisible();
});

it('keeps the navigation and says so when the code of a page cannot be fetched, until the reader goes elsewhere', async () => {
  fakeApi();
  // React reports what the boundary caught; the report is not what this test is about.
  vi.spyOn(console, 'error').mockImplementation(() => undefined);
  const gone = lazy(() =>
    Promise.reject(new TypeError('Failed to fetch dynamically imported module')),
  );
  const { user } = renderApp('/service', { Service: gone });

  expect(
    await screen.findByRole('heading', { name: 'This page could not be loaded' }),
  ).toBeVisible();
  expect(screen.getByRole('button', { name: 'Reload' })).toBeVisible();
  await user.click(navigation().getByRole('link', { name: /^Replays/ }));

  expect(await screen.findByRole('heading', { name: 'Replays' })).toBeVisible();
});
