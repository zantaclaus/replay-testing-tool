import { expect, test } from '@playwright/test';
import { responses } from '../../src/api/responses';
import { inService, occurrences } from '../../src/stack/compose';
import { tool1 } from '../../src/tools';

/** Every personal field and note the loader writes starts with this, and so does the member id in every input. */
const canary = 'CANARY-';

test('the recorded runs the suite replayed carry the canary in every personal field and in their inputs', async () => {
  const counts = await inService('mysql', [
    'sh',
    '-c',
    `mysql --user=root --password="$MYSQL_ROOT_PASSWORD" --batch --skip-column-names warehouse --execute "
       SELECT COUNT(*),
         SUM(member_id LIKE '${canary}%' AND member_name LIKE '${canary}%' AND member_email LIKE '${canary}%'),
         SUM(input LIKE '%${canary}%')
       FROM task_runs"`,
  ]);

  const [runs, withPersonalCanary, withInputCanary] = counts.trim().split('\t').map(Number);
  expect(runs).toBeGreaterThan(0);
  expect(withPersonalCanary).toBe(runs);
  expect(withInputCanary).toBeGreaterThan((runs ?? 0) / 2);
});

test('no container log holds a recorded value', async () => {
  const logged = await occurrences(['logs', '--no-color'], [canary, 'tool-1-1', 'tool-2-1']);

  expect(logged['tool-1-1']).toBeGreaterThan(0);
  expect(logged['tool-2-1']).toBeGreaterThan(0);
  expect(logged[canary]).toBe(0);
});

test('the database holds no recorded value', async () => {
  // One whose non-Match runs are sure to be stored, and no longer being written.
  const replay = (await tool1.replays()).find(
    ({ status, totals }) => status === 'done' && totals.mismatch > 0,
  );
  if (replay === undefined) throw new Error('the suite left no replay with a Mismatch behind');
  const dumped = await occurrences(
    ['exec', '--no-TTY', 'postgres', 'pg_dump', '--username=replay', 'replay'],
    [canary, 'COPY public.non_match_run', replay.id],
  );

  expect(dumped['COPY public.non_match_run']).toBe(1);
  expect(dumped[replay.id]).toBeGreaterThan(0);
  expect(dumped[canary]).toBe(0);
});

test('no answer of the API during the suite holds a recorded value', () => {
  const answered = responses.all();

  for (const endpoint of [
    /^POST \/replays 202$/m,
    /^GET \/replays 200$/m,
    /^GET \/replays\/[0-9a-f-]{36} 200$/m,
    /^GET \/replays\/[0-9a-f-]{36}\/timings 200$/m,
    /^GET \/replays\/[0-9a-f-]{36}\/source\/.+ 200$/m,
    /^POST \/replays\/[0-9a-f-]{36}\/stop 409$/m,
    /^POST \/replays 400$/m,
    /^GET \/images 200$/m,
    /^GET \/pull-tests\/[0-9a-f-]{36} 200$/m,
    /^GET \/service\/readiness 200$/m,
  ]) {
    expect(answered).toMatch(endpoint);
  }
  expect(answered).not.toContain(canary);
});
