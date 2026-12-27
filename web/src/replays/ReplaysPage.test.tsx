import { screen, waitFor, within } from '@testing-library/react';
import type { UserEvent } from '@testing-library/user-event';
import { answer, fakeApi, sampleRoutes } from '../test/fakeApi';
import { renderApp } from '../test/renderApp';
import { aReplay } from '../test/replays';

const replaysCard = () => screen.getByRole('region', { name: 'Replays' });
const replayRows = () => within(replaysCard()).getAllByRole('row').slice(1);
const rowOf = (shortId: string) =>
  within(replaysCard()).findByRole('row', { name: new RegExp(shortId) });

const RUNNING = '5c1d9e0b-7a2f-4b3c-9d4e-6f8a0b1c2d3e';

it('lists every replay with its hours, its status and its result', async () => {
  fakeApi();

  renderApp('/replays');

  const partial = within(await rowOf('3f9c2a71'));
  expect(partial.getByRole('link', { name: 'allocate-order' })).toHaveAttribute(
    'href',
    '/replays/3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03/overview',
  );
  expect(partial.getByText('8 Dec 00:00 - 8 Dec 03:00')).toBeVisible();
  expect(partial.getByText('Done')).toBeVisible();
  expect(partial.getByText('1 hour failed')).toBeVisible();
  expect(partial.getByText('Partial, 96 Mismatch')).toBeVisible();
  expect(replayRows()).toHaveLength(6);
});

it('shows the progress of a running replay and the queue position of a queued one', async () => {
  fakeApi();

  renderApp('/replays');

  const running = within(await rowOf('5c1d9e0b'));
  expect(running.getByText('Running')).toBeVisible();
  expect(running.getByRole('progressbar', { name: 'Hours ended' })).toHaveAttribute(
    'aria-valuenow',
    '25',
  );
  expect(running.getByText('1/4 hours')).toBeVisible();
  expect(within(await rowOf('e7a24c90')).getByText('Position 3')).toBeVisible();
});

it('draws the verdicts of a finished replay as a bar that can be read aloud', async () => {
  fakeApi();

  renderApp('/replays');

  const done = within(await rowOf('d4e8f1a3'));
  expect(done.getByRole('img', { name: '116,791 Match' })).toBeVisible();
  expect(done.getByText('No Mismatch')).toBeVisible();
});

it('says the list is loading until the tool answers', () => {
  fakeApi();

  renderApp('/replays');

  expect(within(replaysCard()).getByRole('table')).toHaveAttribute('aria-busy', 'true');
});

it('counts the replays of each status on the tabs', async () => {
  fakeApi();

  renderApp('/replays');

  const tabs = within(screen.getByRole('navigation', { name: 'Filter by status' }));
  expect(await tabs.findByRole('link', { name: 'All 6' })).toHaveAttribute('aria-current', 'page');
  expect(tabs.getByRole('link', { name: 'Not finished 2' })).toBeVisible();
  expect(tabs.getByRole('link', { name: 'Done 2' })).toBeVisible();
  expect(tabs.getByRole('link', { name: 'Failed 1' })).toBeVisible();
  expect(tabs.getByRole('link', { name: 'Stopped 1' })).toBeVisible();
});

it('keeps only the replays of a status tab and puts the status in the URL', async () => {
  fakeApi();
  const { user, address } = renderApp('/replays');

  await user.click(await screen.findByRole('link', { name: 'Failed 1' }));

  expect(address()).toBe('/replays?status=failed');
  expect(replayRows()).toHaveLength(1);
  expect(within(await rowOf('2b6d9e14')).getByText('No hour finished')).toBeVisible();
});

it('opens already filtered from a link that carries a status and a search', async () => {
  fakeApi();

  renderApp('/replays?status=done&q=81c4');

  await rowOf('d4e8f1a3');
  expect(replayRows()).toHaveLength(1);
  expect(screen.getByRole('searchbox', { name: 'Search replays' })).toHaveValue('81c4');
  expect(screen.getByRole('link', { name: 'Done 1' })).toHaveAttribute('aria-current', 'page');
});

it('narrows the list as a search is typed and puts the search in the URL', async () => {
  fakeApi();
  const { user, address } = renderApp('/replays');
  await rowOf('d4e8f1a3');

  await user.type(screen.getByRole('searchbox', { name: 'Search replays' }), '9f3e');

  expect(address()).toBe('/replays?q=9f3e');
  expect(replayRows()).toHaveLength(1);
  expect(within(await rowOf('9f3e6b21')).getByText('Stopped')).toBeVisible();
});

it('offers the handlers of the list as a filter and puts the choice in the URL', async () => {
  fakeApi();
  const { user, address } = renderApp('/replays');
  await rowOf('d4e8f1a3');

  await user.click(screen.getByRole('button', { name: 'Handler All handlers' }));
  await user.click(screen.getByRole('option', { name: 'allocate-order' }));

  expect(address()).toBe('/replays?handler=allocate-order');
  expect(replayRows()).toHaveLength(6);
});

describe('with more replays than one page holds', () => {
  const eleven = () => ({
    replays: Array.from({ length: 11 }, (_, index) =>
      aReplay('done', { id: `00000000-0000-4000-8000-0000000000${10 + index}` }),
    ),
    more: false,
  });

  it('shows ten a page, and keeps the page in the URL', async () => {
    fakeApi({ ...sampleRoutes(), 'GET /replays': eleven() });
    const { user, address } = renderApp('/replays');
    expect(await within(replaysCard()).findByText('1-10 of 11')).toBeVisible();
    expect(replayRows()).toHaveLength(10);

    await user.click(screen.getByRole('button', { name: 'Next page' }));

    expect(address()).toBe('/replays?page=2');
    expect(replayRows()).toHaveLength(1);
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Previous page' }));
    expect(address()).toBe('/replays');
  });

  it('starts again from the first page when a search is typed', async () => {
    fakeApi({ ...sampleRoutes(), 'GET /replays': eleven() });
    const { user, address } = renderApp('/replays?page=2');
    await within(replaysCard()).findByText('11-11 of 11');

    await user.type(screen.getByRole('searchbox', { name: 'Search replays' }), 'a');

    expect(address()).toBe('/replays?q=a');
    expect(replayRows()).toHaveLength(10);
  });
});

it('says that older replays are left out when the tool lists only the latest', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /replays': { replays: [aReplay('done')], more: true } });

  renderApp('/replays');

  expect(await screen.findByText(/^Older replays are left out/)).toBeVisible();
});

it('says so when no replay matches the filters', async () => {
  fakeApi();

  renderApp('/replays?q=no-such-replay');

  expect(await screen.findByText('No replay matches these filters.')).toBeVisible();
});

it('says what went wrong when the list cannot be loaded, and no longer says it is loading', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /replays': answer(500, { error: 'internal error' }) });

  renderApp('/replays');

  expect(await within(replaysCard()).findByRole('alert')).toHaveTextContent(
    'The tool failed to answer. Its log says why.',
  );
  expect(within(replaysCard()).queryByRole('table')).not.toBeInTheDocument();
});

it('asks for the list again on "Try again" after it could not be loaded', async () => {
  const routes = sampleRoutes();
  const { 'GET /replays': list } = routes;
  routes['GET /replays'] = answer(500, { error: 'internal error' });
  fakeApi(routes);
  const { user } = renderApp('/replays');
  const tryAgain = await within(replaysCard()).findByRole('button', { name: 'Try again' });

  routes['GET /replays'] = list;
  await user.click(tryAgain);

  await rowOf('d4e8f1a3');
  expect(within(replaysCard()).queryByRole('alert')).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
});

const askToStop = async (user: UserEvent) => {
  await rowOf('5c1d9e0b');
  await user.click(screen.getByRole('button', { name: 'Actions for 5c1d9e0b' }));
  await user.click(screen.getByRole('menuitem', { name: 'Stop' }));
  return within(screen.getByRole('alertdialog', { name: 'Stop replay 5c1d9e0b?' }));
};

it('Stop in the actions of a replay asks first, and Keep running leaves the replay alone', async () => {
  const { sent } = fakeApi();
  const { user } = renderApp('/replays');

  const question = await askToStop(user);
  expect(question.getByText(/This cannot be undone\./)).toBeVisible();
  await user.click(question.getByRole('button', { name: 'Keep running' }));

  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Actions for 5c1d9e0b' })).toHaveFocus();
  expect(sent.filter((request) => request.method === 'POST')).toEqual([]);
});

it('asks the tool to stop a replay once Stop replay confirms it', async () => {
  const { sent } = fakeApi({ ...sampleRoutes(), [`POST /replays/${RUNNING}/stop`]: answer(204) });
  const { user } = renderApp('/replays');

  const question = await askToStop(user);
  await user.click(question.getByRole('button', { name: 'Stop replay' }));

  await waitFor(() => {
    expect(sent).toContainEqual({ method: 'POST', path: `/replays/${RUNNING}/stop` });
  });
  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
});

it('says why when the tool refuses to stop a replay', async () => {
  fakeApi({
    ...sampleRoutes(),
    [`POST /replays/${RUNNING}/stop`]: answer(409, { error: 'replay already ended' }),
  });
  const { user } = renderApp('/replays');

  const question = await askToStop(user);
  await user.click(question.getByRole('button', { name: 'Stop replay' }));

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Could not stop the replay. The replay had already ended.',
  );
});

it('does not offer to stop a replay that has ended', async () => {
  fakeApi();
  const { user } = renderApp('/replays');
  await rowOf('d4e8f1a3');

  await user.click(screen.getByRole('button', { name: 'Actions for d4e8f1a3' }));

  expect(screen.getByRole('menuitem', { name: 'Replay again' })).toBeVisible();
  expect(screen.queryByRole('menuitem', { name: 'Stop' })).not.toBeInTheDocument();
});

it('closes the actions of a replay on Escape and gives the focus back to their button', async () => {
  fakeApi();
  const { user } = renderApp('/replays');
  await rowOf('d4e8f1a3');
  const actions = screen.getByRole('button', { name: 'Actions for d4e8f1a3' });

  await user.click(actions);
  await user.keyboard('{Escape}');

  expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  expect(actions).toHaveFocus();
});

it('moves through the actions of a replay with the arrow keys, around the ends', async () => {
  fakeApi();
  const { user } = renderApp('/replays');
  await rowOf('5c1d9e0b');
  await user.click(screen.getByRole('button', { name: 'Actions for 5c1d9e0b' }));
  const again = screen.getByRole('menuitem', { name: 'Replay again' });
  const stop = screen.getByRole('menuitem', { name: 'Stop' });
  expect(again).toHaveFocus();

  await user.keyboard('{ArrowDown}');
  expect(stop).toHaveFocus();
  await user.keyboard('{ArrowDown}');
  expect(again).toHaveFocus();
  await user.keyboard('{ArrowUp}');
  expect(stop).toHaveFocus();
});

it('opens the New replay form filled from a replay on "Replay again"', async () => {
  fakeApi();
  const { user, address } = renderApp('/replays');
  await rowOf('d4e8f1a3');

  await user.click(screen.getByRole('button', { name: 'Actions for d4e8f1a3' }));
  await user.click(screen.getByRole('menuitem', { name: 'Replay again' }));

  expect(screen.getByRole('heading', { name: 'Replay again' })).toBeVisible();
  expect(address()).toBe(
    '/replays/new?image=81c4a9d2e07b5f3a6c1d9e4b2a7f0c8d5e3b1a69&handler=allocate-order' +
      '&from=2026120800&to=2026120802&again=d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f',
  );
});
