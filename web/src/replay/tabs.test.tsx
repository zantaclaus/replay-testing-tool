import { screen, within } from '@testing-library/react';
import { sample } from '../test/contract';
import { answer, fakeApi, replayRoutes } from '../test/fakeApi';
import { renderApp } from '../test/renderApp';

const LINE_ALLOCATOR = 'com/example/allocation/LineAllocator.scala';
const CODECS = 'com/example/allocation/generated/Codecs.scala';

const card = async (name: string) => within(await screen.findByRole('region', { name }));

/** As many lines as the coverage samples speak of, each saying its own number. */
const sourceText = {
  path: LINE_ALLOCATOR,
  text: Array.from({ length: 56 }, (_, index) => `line ${index + 1}\n`).join(''),
};

function open(name: string, address: string, changes: Record<string, unknown> = {}) {
  const { id, routes } = replayRoutes(name);
  const api = fakeApi({
    ...routes,
    [`GET /replays/${id}/source/${LINE_ALLOCATOR}`]: sourceText,
    ...changes,
  });
  return { id, api, ...renderApp(`/replays/${id}/${address}`) };
}

const PARTIAL = 'done.coverage-off';

describe('Not a Match', () => {
  it('lists the groups, Mismatch first, and opens the first one', async () => {
    open(PARTIAL, 'not-a-match');

    const groups = (await card('Groups')).getAllByRole('link');
    expect(groups.map((group) => group.textContent)).toEqual([
      expect.stringContaining('Mismatch:state:/lines/*/status'),
      expect.stringContaining('state:/lines/*/total'),
      expect.stringContaining('fraud.screen'),
      expect.stringContaining("Couldn't replay:task type"),
      expect.stringContaining('input'),
      expect.stringContaining('Expected mismatch:state:/lines/*/warehouse'),
    ]);
    expect(groups[0]).toHaveAttribute('aria-current', 'true');
    expect(screen.getByRole('heading', { name: 'state:/lines/*/status' })).toBeVisible();
    expect((await card('Groups')).getByRole('status')).toHaveTextContent('6 groups');
  });

  it('typing a search narrows the list where it stands, without bringing it in again', async () => {
    const { user } = open(PARTIAL, 'not-a-match');
    const list = (await card('Groups')).getByRole('list');

    await user.type(screen.getByRole('searchbox', { name: 'Search groups' }), 'fraud');

    expect(within(list).getAllByRole('listitem')).toHaveLength(1);
    expect(list).toBeInTheDocument();
  });

  it('opens the group named in the address, with its counts and example runs', async () => {
    open(PARTIAL, `not-a-match?group=${encodeURIComponent('unrecorded call:fraud.screen')}`);

    const group = await card('fraud.screen');
    expect(group.getByText('unrecorded call')).toBeVisible();
    expect(group.getByText('12')).toBeVisible();
    expect(group.getByText('0.015%')).toBeVisible();
    expect(group.getByText('8 Dec 00:00 to 01:00')).toBeVisible();
    expect(group.getByRole('heading', { name: /^Example runs/ })).toBeVisible();
  });

  it('shows where one run differs by path and kind, and never a value', async () => {
    open(PARTIAL, 'not-a-match');

    const differences = within(
      (await card('state:/lines/*/status')).getByRole('table', {
        name: 'Differences of one run of this group',
      }),
    );
    expect(differences.getAllByRole('columnheader').map((cell) => cell.textContent)).toEqual([
      'Path',
      'Kind',
      'Means',
    ]);
    expect(differences.getAllByRole('row')[1]).toHaveTextContent(
      'state:/lines/*/statuschangedThe value differs',
    );
  });

  it('choosing a group puts it in the address', async () => {
    const { id, user, address } = open(PARTIAL, 'not-a-match');

    await user.click((await card('Groups')).getByRole('link', { name: /task type/ }));

    expect(address()).toBe(`/replays/${id}/not-a-match?group=out+of+scope%3Atask+type`);
    expect(screen.getByRole('heading', { name: 'task type' })).toBeVisible();
  });

  it('a verdict filter narrows the groups and lives in the address', async () => {
    const { id, user, address } = open(PARTIAL, 'not-a-match');

    await user.click(await screen.findByRole('button', { name: "Couldn't replay 2" }));

    expect(address()).toBe(`/replays/${id}/not-a-match?verdict=couldn%27t+replay`);
    expect((await card('Groups')).getAllByRole('link')).toHaveLength(2);
    expect(screen.getByRole('button', { name: "Couldn't replay 2" })).toBePressed();
    expect(screen.getByRole('heading', { name: 'task type' })).toBeVisible();
  });

  it('a search from the address narrows the groups', async () => {
    open(PARTIAL, 'not-a-match?q=fraud');

    const groups = await card('Groups');
    expect(groups.getByRole('searchbox', { name: 'Search groups' })).toHaveValue('fraud');
    expect(groups.getAllByRole('link')).toHaveLength(1);
  });

  it('says so when no group matches the search', async () => {
    open(PARTIAL, 'not-a-match?q=nothing-like-it');

    expect((await card('Groups')).getByRole('status')).toHaveTextContent(
      'No group matches these filters.',
    );
    expect(screen.queryByRole('region', { name: /state:/ })).not.toBeInTheDocument();
  });

  it('copies the example run ids of a group', async () => {
    const { user } = open(PARTIAL, 'not-a-match');

    await user.click(await screen.findByRole('button', { name: 'Copy 2 run ids' }));

    expect(await screen.findByRole('button', { name: 'Run ids copied' })).toBeVisible();
    expect(await navigator.clipboard.readText()).toBe(
      'run-2026120800-001204\nrun-2026120801-000377',
    );
  });

  it('lists the first 8 example runs of a group and says how many more Copy takes', async () => {
    const { id, routes } = replayRoutes(PARTIAL);
    const detail = routes[`GET /replays/${id}`] as {
      report: { groups: { examples: { runId: string; hour: string }[] }[] };
    };
    for (const group of detail.report.groups)
      group.examples = Array.from({ length: 11 }, (_, index) => ({
        runId: `run-2026120800-${index}`,
        hour: '2026120800',
      }));
    fakeApi(routes);
    const { user } = renderApp(`/replays/${id}/not-a-match`);

    const runs = within(await screen.findByRole('list', { name: /^Example runs/ }));
    expect(runs.getAllByText(/^run-2026120800-/)).toHaveLength(8);
    expect(runs.getByText('and 3 more, all copied with Copy')).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Copy 11 run ids' }));

    expect((await navigator.clipboard.readText()).split('\n')).toHaveLength(11);
  });

  it('says every run is a Match when there is no group', async () => {
    open('done', 'not-a-match');

    expect(
      await screen.findByText('Every run is a Match, so there is no group to show.'),
    ).toBeVisible();
  });
});

describe('Coverage', () => {
  it('sums up the lines and opens the file with the most gap lines', async () => {
    open('done', 'coverage');

    const summary = await card('Coverage summary');
    expect(summary.getByRole('heading', { name: '97.76% of 224 lines covered' })).toBeVisible();
    expect(
      summary.getByText(
        '5 lines were missed or only partly covered (3 missed, 2 partly), in 1 of 3 files.',
      ),
    ).toBeVisible();
    const files = within((await card('Files')).getByRole('list')).getAllByRole('link');
    expect(files).toHaveLength(3);
    expect(files[0]).toHaveTextContent('LineAllocator.scala');
    expect(files[0]).toHaveAttribute('aria-current', 'true');
    expect(await screen.findByRole('heading', { name: LINE_ALLOCATOR })).toBeVisible();
  });

  it('marks each line of the source as covered, partly covered or missed', async () => {
    open('done', 'coverage');

    const lines = within(
      await screen.findByRole('list', { name: 'Source with coverage marks' }),
    ).getAllByRole('listitem');
    expect(lines).toHaveLength(56);
    expect(lines[25]).toHaveTextContent('covered26line 26');
    expect(lines[26]).toHaveTextContent('partly covered27line 27');
    expect(lines[27]).toHaveTextContent('missed28line 28');
    expect(lines[30]).toHaveTextContent(/^31line 31$/);
  });

  it('tints each marked line in the colour of its mark and leaves a line with no code plain', async () => {
    open('done', 'coverage');

    const lines = within(
      await screen.findByRole('list', { name: 'Source with coverage marks' }),
    ).getAllByRole('listitem');
    expect(lines[25]).toHaveClass('marked', 'green');
    expect(lines[26]).toHaveClass('marked', 'warn');
    expect(lines[27]).toHaveClass('marked', 'red');
    expect(lines[30]).not.toHaveClass('marked');
  });

  it('points at the line named in the address and tells which gap it is in', async () => {
    open('done', `coverage?file=${LINE_ALLOCATOR}&line=28`);

    const source = await card(LINE_ALLOCATOR);
    expect(source.getByText(/^Gap 2 of 3: lines 28-30\./)).toBeVisible();
    const pointedAt = (await source.findAllByRole('listitem')).filter(
      (line) => line.getAttribute('aria-current') === 'true',
    );
    expect(pointedAt.map((line) => line.textContent)).toEqual(['✕missed28line 28']);
  });

  it('Next gap moves the line in the address to the next gap', async () => {
    const { id, user, address } = open('done', `coverage?file=${LINE_ALLOCATOR}&line=28`);

    await user.click(await screen.findByRole('link', { name: 'Next gap' }));

    expect(address()).toBe(
      `/replays/${id}/coverage?file=${encodeURIComponent(LINE_ALLOCATOR)}&line=44`,
    );
    expect(screen.queryByRole('link', { name: 'Next gap' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Previous gap' })).toBeVisible();
  });

  it('the gaps view lists every gap, and choosing one puts file and line in the address', async () => {
    const { id, user, address } = open('done', 'coverage?view=gaps');

    const gaps = (await card('Gaps')).getAllByRole('link', { name: /^Lines? / });
    expect(gaps.map((gap) => gap.textContent)).toEqual([
      'Line 27~partly coveredLineAllocator.scala',
      'Lines 28-30✕missedLineAllocator.scala',
      'Line 44~partly coveredLineAllocator.scala',
    ]);
    await user.click(gaps[1] as HTMLElement);

    expect(address()).toBe(
      `/replays/${id}/coverage?view=gaps&file=${encodeURIComponent(LINE_ALLOCATOR)}&line=28`,
    );
  });

  it('a search in the gaps view leaves the gaps of the files that match', async () => {
    const { user } = open('done', 'coverage?view=gaps');

    await user.type(await screen.findByRole('searchbox', { name: 'Search files' }), 'Codecs');

    expect(await screen.findByText('No gap is in a file that matches this search.')).toBeVisible();
    expect((await card('Gaps')).queryByRole('link', { name: /^Lines? / })).not.toBeInTheDocument();
  });

  it('files can be narrowed to those with a gap', async () => {
    const { id, user, address } = open('done', 'coverage');

    await user.click(await screen.findByRole('checkbox', { name: 'Only files with a gap, 1' }));

    expect(address()).toBe(`/replays/${id}/coverage?gaps=only`);
    expect(within((await card('Files')).getByRole('list')).getAllByRole('link')).toHaveLength(1);
  });

  it('a file whose source was not kept lists its gaps without the code', async () => {
    const { api } = open('done', `coverage?file=${CODECS}`);

    expect(
      await screen.findByText(
        'The source text of this file was not kept: not under sources. The gaps are listed without the code.',
      ),
    ).toBeVisible();
    expect(api.sent.filter(({ path }) => path.includes('/source/'))).toEqual([]);
  });

  it('says so when the source text cannot be fetched', async () => {
    const { id } = replayRoutes('done');
    open('done', 'coverage', {
      [`GET /replays/${id}/source/${LINE_ALLOCATOR}`]: answer(404, {
        error: 'unknown source file',
      }),
    });

    expect(
      await screen.findByText(
        'The source text of this file was not kept. The gaps are listed without the code.',
      ),
    ).toBeVisible();
    expect(screen.getByText('Lines 28-30')).toBeVisible();
  });

  it('says coverage was off and offers to replay again with coverage', async () => {
    open(PARTIAL, 'coverage');

    const off = await card('Coverage off');
    expect(off.getByText(/^This replay was started with coverage off/)).toBeVisible();
    expect(off.getByRole('link', { name: 'Replay again with coverage' })).toBeVisible();
  });

  it('says coverage was not measured when not every hour finished', async () => {
    open('stopped', 'coverage');

    const notMeasured = await card('Coverage was not measured');
    expect(
      notMeasured.getByText(/^Coverage is measured only when every hour finished/),
    ).toBeVisible();
    expect(notMeasured.getByRole('link', { name: 'Replay again' })).toBeVisible();
  });
});

describe('Rules', () => {
  it('lists every rule with its status and the runs it applied to', async () => {
    open(PARTIAL, 'rules');

    const rows = (await card('Rules of this replay')).getAllByRole('row').slice(1);
    expect(rows).toHaveLength(4);
    expect(rows.filter((row) => within(row).queryByText('Approved'))).toHaveLength(3);
    const proposed = rows.find((row) => within(row).queryByText('Proposed'));
    expect(proposed).toHaveTextContent('state:/lines/*/total');
  });

  it('tells the runs a proposed rule would cover apart from the runs an approved rule applied to', async () => {
    open(PARTIAL, 'rules');

    const rows = (await card('Rules of this replay')).getAllByRole('row').slice(1);
    const proposed = rows.find((row) => within(row).queryByText('Proposed'));
    expect(within(proposed as HTMLElement).getByText('Would cover 33')).toBeVisible();
    expect(within(rows[0] as HTMLElement).getByText('79,841')).toBeVisible();
  });

  it('the proposed filter lives in the address', async () => {
    const { id, user, address } = open(PARTIAL, 'rules');

    await user.click(await screen.findByRole('button', { name: 'Proposed 1' }));

    expect(address()).toBe(`/replays/${id}/rules?show=proposed`);
    expect((await card('Rules of this replay')).getAllByRole('row')).toHaveLength(2);
  });

  it('says so when no rule is left by the filter', async () => {
    open('done', 'rules?show=proposed');

    expect(await screen.findByText('No rule matches this filter.')).toBeVisible();
  });
});

describe('Hours', () => {
  it('lists every hour with its status, counts and replay time, and adds them up', async () => {
    open(PARTIAL, 'hours');

    const rows = (await card('Every hour')).getAllByRole('row').slice(1);
    expect(rows.map((row) => row.textContent)).toEqual([
      expect.stringMatching(/^8 Dec 00:00Finished41,62744744 Mismatch1 min 0 s1/),
      expect.stringMatching(/^8 Dec 01:00Finished38,21442452 Mismatch56\.1 s1/),
      expect.stringMatching(/^8 Dec 02:00FailedAttempts exhausted00No Mismatch3/),
      expect.stringMatching(/^3 hours2 finished, 1 failed79,84187196 Mismatch1 min 57 s5/),
    ]);
    expect(screen.getByRole('img', { name: '3 hours: 2 finished, 1 failed' })).toBeVisible();
  });

  it('shows the attempts of the first failed hour until another is picked', async () => {
    open(PARTIAL, 'hours');

    const attempts = await card('Attempts at 8 Dec 02:00');
    const [first, second, third] = await attempts.findAllByRole('listitem');
    expect(first).toHaveTextContent('Attempt 1Not replayed: bucket unreachable');
    expect(second).toHaveTextContent('Attempt 2JVM lost');
    expect(third).toHaveTextContent('Attempt 3Lease lost');
    expect(first).toHaveTextContent('on instance 5b0c7e1a');
    expect(within(first as HTMLElement).getAllByText('Not reached')).toHaveLength(2);
  });

  it('picking an hour puts it in the address and shows its attempts', async () => {
    const { id, user, address } = open(PARTIAL, 'hours');

    await user.click(await screen.findByRole('link', { name: '8 Dec 00:00' }));

    expect(address()).toBe(`/replays/${id}/hours?hour=2026120800`);
    const attempts = await card('Attempts at 8 Dec 00:00');
    expect(await attempts.findByText('Saved')).toBeVisible();
    expect(attempts.getAllByRole('listitem')).toHaveLength(1);
  });

  it('shows where the time of every attempt went, step by step', async () => {
    open(PARTIAL, 'hours');

    const time = await card('Where the time went');
    expect(await time.findByText('Added up over the 5 attempts of every hour.')).toBeVisible();
    expect(
      time.getByRole('img', { name: /^Time of all attempts by step: Queue 1 min 23 s, / }),
    ).toBeVisible();
    expect(time.getByText('50%')).toBeVisible();
  });

  it('the failed filter lives in the address', async () => {
    const { id, user, address } = open(PARTIAL, 'hours');

    await user.click(await screen.findByRole('button', { name: 'Failed 1' }));

    expect(address()).toBe(`/replays/${id}/hours?show=failed`);
    expect((await card('Every hour')).getAllByRole('row')).toHaveLength(3);
  });

  it('says so when the timings cannot be loaded, and still lists the hours', async () => {
    const { id } = replayRoutes(PARTIAL);
    open(PARTIAL, 'hours', {
      [`GET /replays/${id}/timings`]: answer(500, { error: 'internal error' }),
    });

    expect(await screen.findByText(/^Could not load the timings\./)).toBeVisible();
    expect((await card('Every hour')).getAllByRole('row')).toHaveLength(5);
    expect(screen.queryByText('No instance claimed this hour.')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Where the time went' })).not.toBeInTheDocument();
  });

  it('asks for the timings again on "Try again" after they could not be loaded', async () => {
    const { id, routes } = replayRoutes(PARTIAL);
    const { [`GET /replays/${id}/timings`]: timings } = routes;
    routes[`GET /replays/${id}/timings`] = answer(500, { error: 'internal error' });
    fakeApi(routes);
    const { user } = renderApp(`/replays/${id}/hours`);
    const tryAgain = await screen.findByRole('button', { name: 'Try again' });

    routes[`GET /replays/${id}/timings`] = timings;
    await user.click(tryAgain);

    const time = await card('Where the time went');
    expect(await time.findByText('Added up over the 5 attempts of every hour.')).toBeVisible();
    expect(screen.queryByText(/^Could not load the timings\./)).not.toBeInTheDocument();
  });

  it('an attempt still going is in flight', async () => {
    const { id } = replayRoutes('stopped');
    open('stopped', 'hours?hour=2026120801', {
      [`GET /replays/${id}/timings`]: sample('replay.timings.in-flight'),
    });

    const attempts = await card('Attempts at 8 Dec 01:00');
    expect(await attempts.findByText('In flight')).toBeVisible();
  });
});
