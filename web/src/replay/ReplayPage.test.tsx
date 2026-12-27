import { screen, within } from '@testing-library/react';
import { sample } from '../test/contract';
import { answer, fakeApi, replayRoutes, sampleRoutes } from '../test/fakeApi';
import { renderApp } from '../test/renderApp';

/** Long enough for a page that asks every 3 s to have asked again. */
const NEXT_POLL_MILLIS = 5_000;

const card = async (name: string) => within(await screen.findByRole('region', { name }));
const list = (name: string) => within(screen.getByRole('list', { name }));

function open(name: string, tab = 'overview', changes: Record<string, unknown> = {}) {
  const { id, routes } = replayRoutes(name);
  const api = fakeApi({ ...routes, ...changes });
  return { id, api, ...renderApp(`/replays/${id}/${tab}`) };
}

it('says the replay is loading until the tool answers', () => {
  open('done');

  expect(screen.getByRole('status', { name: 'Loading the replay' })).toBeVisible();
});

it('says so when the replay is not known', async () => {
  const id = '00000000-0000-4000-8000-000000000000';
  fakeApi({ ...sampleRoutes(), [`GET /replays/${id}`]: answer(404, { error: 'unknown replay' }) });

  renderApp(`/replays/${id}/overview`);

  expect(await screen.findByText('There is no such replay.')).toBeVisible();
  expect(screen.getByRole('heading', { name: 'Replay 00000000' })).toBeVisible();
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
});

it('asks for the replay again on "Try again" after it could not be loaded', async () => {
  const { id, routes } = replayRoutes('done');
  const detail = routes[`GET /replays/${id}`];
  routes[`GET /replays/${id}`] = answer(500, { error: 'internal error' });
  fakeApi(routes);
  const { user } = renderApp(`/replays/${id}/overview`);
  const tryAgain = await screen.findByRole('button', { name: 'Try again' });
  expect(screen.getByRole('alert')).toHaveTextContent('The tool failed to answer.');

  routes[`GET /replays/${id}`] = detail;
  await user.click(tryAgain);

  expect(await screen.findByRole('navigation', { name: 'Report' })).toBeVisible();
  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
});

it('a tab the page does not have is not found', async () => {
  const { id, routes } = replayRoutes('done');
  fakeApi(routes);

  renderApp(`/replays/${id}/latency`);

  expect(await screen.findByRole('heading', { name: 'No such page' })).toBeVisible();
});

it('a queued replay shows its place in the queue and its hours waiting', async () => {
  open('queued');

  expect(await screen.findByRole('heading', { name: 'Waiting for a free worker' })).toBeVisible();
  expect(
    screen.getByText('Position 3 in the queue: 2 replays are ahead of this one.'),
  ).toBeVisible();
  expect(list('Queue').getAllByRole('listitem')).toHaveLength(3);
  expect(
    within(list('Steps').getAllByRole('listitem')[0] as HTMLElement).getByText('Position 3'),
  ).toBeVisible();
  expect(screen.getByRole('img', { name: '3 hours: 3 queued' })).toBeVisible();
  expect(screen.queryByRole('navigation', { name: 'Report' })).not.toBeInTheDocument();
});

it('a running replay shows hours ended, runs done and the verdicts so far', async () => {
  open('running');

  const progress = await card('Progress');
  expect(await progress.findByText('82,527')).toBeVisible();
  expect(progress.getByRole('progressbar', { name: 'Hours ended' })).toHaveAttribute(
    'aria-valuenow',
    '25',
  );
  expect(progress.getByText('2 running, 1 queued')).toBeVisible();
  expect(
    progress.getByText('The total is known once every hour has counted its runs: 2 of 4 have.'),
  ).toBeVisible();
  expect(progress.getByText('41,180')).toBeVisible();
  expect(progress.getByText('98.92%')).toBeVisible();
  expect(screen.getByText(/^Live\. Updates every 3 s, last at \d\d:\d\d:\d\d\.$/)).toBeVisible();
});

it('only the standing of a running replay is read aloud, not the time of each poll', async () => {
  open('running');

  expect(await screen.findByRole('status', { name: 'Standing' })).toHaveTextContent(
    'Running: 1 of 4 hours ended',
  );
  expect(screen.getByText(/^Live\. Updates every 3 s/).closest('[role=status]')).toBeNull();
});

it('a running replay says in words why an hour failed', async () => {
  const { id, routes } = replayRoutes('running');
  const { replay, hours } = routes[`GET /replays/${id}`] as { replay: object; hours: object[] };
  const [first, ...others] = hours;
  const failed = { ...first, status: 'failed', failure: 'no export' };
  open('running', 'overview', { [`GET /replays/${id}`]: { replay, hours: [failed, ...others] } });

  const [row] = (await card('Failed hours')).getAllByRole('row').slice(1);
  expect(row).toHaveTextContent('8 Dec 00:00No export1 attempt');
});

it('a running replay lists the hours in progress with their runs and attempt', async () => {
  open('running');

  const [counted, counting] = (await card('Hours in progress')).getAllByRole('row').slice(1);
  expect(counted).toHaveTextContent('8 Dec 01:00');
  expect(counted).toHaveTextContent('31,200 of 50,140 runs');
  expect(counting).toHaveTextContent('9,700 (total not counted yet)');
  expect(
    within(counted as HTMLElement).getByRole('progressbar', { name: 'Runs done of 8 Dec 01:00' }),
  ).toHaveAttribute('aria-valuenow', '62');
});

it('Stop asks first, and Keep running leaves the replay alone', async () => {
  const { api, user } = open('running');

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  const confirm = within(screen.getByRole('alertdialog', { name: 'Stop this replay?' }));
  expect(confirm.getByText(/This cannot be undone\./)).toBeVisible();
  expect(confirm.getByRole('button', { name: 'Keep running' })).toHaveFocus();
  await user.click(confirm.getByRole('button', { name: 'Keep running' }));

  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Stop' })).toHaveFocus();
  expect(api.sent.filter((request) => request.method === 'POST')).toEqual([]);
});

it('Escape closes the question without stopping and gives the focus back to Stop', async () => {
  const { api, user } = open('running');

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.keyboard('{Escape}');

  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Stop' })).toHaveFocus();
  expect(api.sent.filter((request) => request.method === 'POST')).toEqual([]);
});

it('the question keeps the keyboard between its two answers', async () => {
  const { user } = open('running');

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.tab();
  expect(screen.getByRole('button', { name: 'Stop replay' })).toHaveFocus();
  await user.tab();

  expect(screen.getByRole('button', { name: 'Keep running' })).toHaveFocus();
});

it('a click on the words of the question leaves the keyboard with the question', async () => {
  const { user } = open('running');

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.click(screen.getByText(/This cannot be undone\./));
  await user.tab({ shift: true });
  expect(screen.getByRole('button', { name: 'Keep running' })).toHaveFocus();
  await user.click(screen.getByText(/This cannot be undone\./));
  await user.keyboard('{Escape}');

  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
});

it('Stop replay stops the replay once confirmed', async () => {
  const { id, routes } = replayRoutes('running');
  const api = fakeApi({ ...routes, [`POST /replays/${id}/stop`]: answer(204) });
  const { user } = renderApp(`/replays/${id}/overview`);

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.click(screen.getByRole('button', { name: 'Stop replay' }));

  expect(api.sent).toContainEqual({ method: 'POST', path: `/replays/${id}/stop`, body: undefined });
  expect(screen.getByRole('button', { name: /^Stop(ping)?$/ })).toHaveFocus();
});

/** A stopped replay as the tool answers it: first without its report, a moment later with it. */
function stoppedAnswers(id: string) {
  const { replay, hours, report } = sample('replay.stopped') as {
    replay: { finishedAt: string };
    hours: unknown;
    report: unknown;
  };
  const withReport = { replay: { ...replay, id }, hours, report };
  const waiting = { replay: { ...withReport.replay, finishedAt: undefined }, hours };
  return { waiting, withReport };
}

it(
  'a stopped replay says its report is being built, and shows it as soon as it is there',
  { timeout: 2 * NEXT_POLL_MILLIS },
  async () => {
    const { id, routes } = replayRoutes('running');
    const { waiting, withReport } = stoppedAnswers(id);
    routes[`POST /replays/${id}/stop`] = answer(204);
    fakeApi(routes);
    const { user } = renderApp(`/replays/${id}/overview`);
    await user.click(await screen.findByRole('button', { name: 'Stop' }));

    routes[`GET /replays/${id}`] = waiting;
    await user.click(screen.getByRole('button', { name: 'Stop replay' }));

    expect(
      await screen.findByText('Building the report of the hours that finished.'),
    ).toBeVisible();
    expect(screen.queryByText(/^Running for/)).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Report' })).not.toBeInTheDocument();

    routes[`GET /replays/${id}`] = withReport;

    expect(
      await screen.findByRole('navigation', { name: 'Report' }, { timeout: NEXT_POLL_MILLIS }),
    ).toBeVisible();
    expect(
      screen.getByText('The report speaks for the hours that finished before Stop.'),
    ).toBeVisible();
  },
);

it(
  'keeps what it shows when the tool fails to answer again, and says it may be out of date',
  { timeout: 2 * NEXT_POLL_MILLIS },
  async () => {
    const { id, routes } = replayRoutes('running');
    fakeApi(routes);
    renderApp(`/replays/${id}/overview`);
    await card('Progress');

    routes[`GET /replays/${id}`] = answer(500, { error: 'internal error' });

    expect(
      await screen.findByText(/What is shown may be out of date\.$/, undefined, {
        timeout: NEXT_POLL_MILLIS,
      }),
    ).toBeVisible();
    expect((await card('Progress')).getByText('82,527')).toBeVisible();
  },
);

it('a replay that is building its report cannot be stopped any more', async () => {
  const { id, routes } = replayRoutes('running');
  const { replay, hours } = routes[`GET /replays/${id}`] as { replay: object; hours: unknown };
  open('running', 'overview', {
    [`GET /replays/${id}`]: { replay: { ...replay, status: 'finalizing' }, hours },
  });

  expect(await screen.findByText('Finalizing', { selector: 'span' })).toBeVisible();
  expect(screen.queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument();
});

it('what went wrong with one replay is not said of the next one opened', async () => {
  const running = replayRoutes('running');
  const done = replayRoutes('done');
  fakeApi({ ...done.routes, ...running.routes });
  const { user, address } = renderApp(`/replays/${running.id}/overview`);
  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.click(screen.getByRole('button', { name: 'Stop replay' }));
  await screen.findByText(/^Could not stop the replay\./);

  const latest = within(screen.getByRole('complementary', { name: 'Navigation' }));
  await user.click(latest.getByRole('link', { name: /Done/ }));

  expect(address()).toBe(`/replays/${done.id}/overview`);
  expect(await screen.findByRole('heading', { name: '100% Match' })).toBeVisible();
  expect(screen.queryByText(/^Could not stop the replay\./)).not.toBeInTheDocument();
});

it('Stop keeps the focus while the replay is being stopped, and does not ask again', async () => {
  const { id, routes } = replayRoutes('running');
  const unanswered = new Promise<Response>(() => undefined);
  fakeApi(routes);
  const { user } = renderApp(`/replays/${id}/overview`);
  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  const tool = vi.fn(() => unanswered);
  vi.stubGlobal('fetch', tool);
  await user.click(screen.getByRole('button', { name: 'Stop replay' }));

  const stopping = await screen.findByRole('button', { name: 'Stopping' });
  expect(stopping).toHaveFocus();
  // A browser takes the focus from a button that becomes disabled; jsdom does not.
  expect(stopping).toBeEnabled();
  expect(stopping).toHaveAttribute('aria-disabled', 'true');
  await user.click(stopping);

  expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
});

it('says so when the replay could not be stopped', async () => {
  const { user } = open('running');

  await user.click(await screen.findByRole('button', { name: 'Stop' }));
  await user.click(screen.getByRole('button', { name: 'Stop replay' }));

  expect(await screen.findByText(/^Could not stop the replay\./)).toBeVisible();
});

it('a replay that has ended cannot be stopped and can be replayed again with coverage on', async () => {
  open('done.coverage-off');

  const again = await screen.findByRole('link', { name: 'Replay again' });
  const query = new URLSearchParams(again.getAttribute('href')?.split('?')[1]);
  expect(Object.fromEntries(query)).toMatchObject({
    handler: 'allocate-order',
    from: '2026120800',
    to: '2026120802',
  });
  expect(query.has('coverage')).toBe(false);
  expect(screen.queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument();
});

it('Copy link puts the address of the page on the clipboard and says so', async () => {
  const { user } = open('done');

  await user.click(await screen.findByRole('button', { name: 'Copy link' }));

  expect(await screen.findByRole('button', { name: 'Link copied' })).toBeVisible();
  expect(screen.getByText('Link copied', { selector: '[role=status]' })).toBeInTheDocument();
  expect(await navigator.clipboard.readText()).toBe(window.location.href);
});

it('a replay whose every hour finished shows its report without a banner', async () => {
  open('done');

  expect(await screen.findByRole('heading', { name: '100% Match' })).toBeVisible();
  expect(screen.getByText('Every run is a Match')).toBeVisible();
  expect(screen.queryByText(/^Partial report/)).not.toBeInTheDocument();
});

it('a done replay with a failed hour says its report is partial', async () => {
  open('done.coverage-off');

  expect(await screen.findByText('Partial report: 1 of 3 hours failed')).toBeVisible();
});

it('the overview shows the Match share and the runs of each other verdict', async () => {
  open('done.coverage-off');

  const verdicts = await card('98.90% Match');
  expect(verdicts.getByText(/of 79,841 runs$/)).toHaveTextContent('78,970 of 79,841 runs');
  expect(verdicts.getByText('871 runs are not a Match')).toBeVisible();
  expect(
    verdicts.getByRole('img', {
      name: "All runs by verdict: 78,970 Match, 96 Mismatch, 152 Couldn't replay, 623 Expected mismatch",
    }),
  ).toBeVisible();
  expect(verdicts.getByText(/96 runs · 0\.12% · 3 groups/)).toBeVisible();
  expect(verdicts.getByText(/623 runs · 0\.78% · 1 group/)).toBeVisible();
});

it('a verdict of the overview leads to its groups', async () => {
  const { id, user, address } = open('done.coverage-off');

  await user.click((await card('98.90% Match')).getByRole('link', { name: /^Mismatch/ }));

  expect(address()).toBe(`/replays/${id}/not-a-match?verdict=mismatch`);
});

it('the overview charts the runs that are not a Match per hour', async () => {
  open('done.coverage-off');

  expect(await screen.findByRole('heading', { name: 'Not a Match per hour' })).toBeVisible();
  expect(
    screen.getByRole('img', {
      name: 'Runs that are not a Match per hour: at most 447 runs in one hour.',
    }),
  ).toBeVisible();
});

it('a replay with coverage off offers to replay again with coverage', async () => {
  open('done.coverage-off');

  const coverage = await card('Coverage');
  expect(await coverage.findByText('Off')).toBeVisible();
  expect(coverage.getByRole('link', { name: 'Replay again with coverage' })).toBeVisible();
});

it('the overview sums up measured coverage and names the files with gaps', async () => {
  open('done');

  const coverage = await card('Coverage');
  expect(await coverage.findByText('97.76%')).toBeVisible();
  expect(coverage.getByText('LineAllocator.scala')).toBeVisible();
});

it('a failed replay names its failure above a report without runs', async () => {
  const { id } = open('failed');

  expect(await screen.findByText('Replay failed: no hour finished')).toBeVisible();
  expect(screen.getByRole('heading', { name: 'No runs replayed' })).toBeVisible();
  expect(screen.getByText('Warning: not every hour finished with coverage data.')).toBeVisible();
  expect(screen.getByRole('link', { name: 'See the failed hours' })).toHaveAttribute(
    'href',
    `/replays/${id}/hours?show=failed`,
  );
  expect(screen.getByRole('img', { name: '2 hours: 2 failed' })).toBeVisible();
});

it('the overview of a replay with a failed hour names the hour, why it failed and its attempts', async () => {
  const { id } = open('done.coverage-off');

  const [failed] = (await card('Failed hours')).getAllByRole('row').slice(1);
  expect(failed).toHaveTextContent('8 Dec 02:00');
  expect(failed).toHaveTextContent('Attempts exhausted');
  expect(failed).toHaveTextContent('3 attempts');
  expect(within(failed as HTMLElement).getByRole('link')).toHaveAttribute(
    'href',
    `/replays/${id}/hours?show=failed&hour=2026120802`,
  );
});

it('a failed replay without a report shows how far its hours got and why they failed', async () => {
  const { id, routes } = replayRoutes('failed');
  const { replay, hours } = routes[`GET /replays/${id}`] as { replay: object; hours: unknown };
  fakeApi({
    ...routes,
    [`GET /replays/${id}`]: { replay: { ...replay, failure: 'finalize failed' }, hours },
  });

  renderApp(`/replays/${id}/overview`);

  expect(await screen.findByText('Replay failed: finalize failed')).toBeVisible();
  expect(screen.getByRole('img', { name: '2 hours: 2 failed' })).toBeVisible();
  const failedHours = (await card('Failed hours')).getAllByRole('row').slice(1);
  expect(failedHours.map((row) => row.textContent)).toEqual([
    '1 Nov 00:00No export1 attempt',
    '1 Nov 01:00No export1 attempt',
  ]);
  expect(screen.queryByRole('navigation', { name: 'Report' })).not.toBeInTheDocument();
});

it('a stopped replay says how far it got and reports the hours that finished', async () => {
  open('stopped');

  expect(await screen.findByText('Stopped: 1 of 3 hours finished')).toBeVisible();
  expect(
    screen.getByText('The report speaks for the hours that finished before Stop.'),
  ).toBeVisible();
  expect((await card('Coverage')).getByText('Not measured')).toBeVisible();
});

it('the tabs carry what each holds, and the open one is marked', async () => {
  open('done.coverage-off', 'rules');

  const tabs = within(await screen.findByRole('navigation', { name: 'Report' }));
  expect(tabs.getByRole('link', { name: /^Rules/ })).toHaveAttribute('aria-current', 'page');
  expect(tabs.getByRole('link', { name: 'Not a Match 6' })).not.toHaveAttribute('aria-current');
  expect(tabs.getByRole('link', { name: 'Coverage Off' })).toBeVisible();
  expect(tabs.getByRole('link', { name: 'Hours 1 failed' })).toBeVisible();
});

it('a tab opens at an address of its own', async () => {
  const { id, user, address } = open('done.coverage-off');

  await user.click(await screen.findByRole('link', { name: 'Hours 1 failed' }));

  expect(address()).toBe(`/replays/${id}/hours`);
  expect(await screen.findByRole('heading', { name: 'Every hour' })).toBeVisible();
});
