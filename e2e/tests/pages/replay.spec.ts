import type { Page } from '@playwright/test';
import { cleanHours } from '../../src/data';
import { counted, expect, test } from '../../src/pages';
import { tags } from '../../src/planted';
import { replayed, type EndedReplay } from '../../src/replays';
import { tool1 } from '../../src/tools';

/** Every test but the last reads the pages of this one. */
let replay: EndedReplay;

test.beforeAll(async () => {
  replay = await replayed(tool1, { image: tags.v2, handler: 'allocate-order', ...cleanHours });
});

/** `--tone-green-tint` of the pages' design tokens, the same in both themes. */
const greenTint = 'rgba(0, 167, 111, 0.16)';

const main = (page: Page) => page.getByRole('main');
const tab = (page: Page, name: string) =>
  page.getByRole('navigation', { name: 'Report' }).getByRole('link', { name });

test('Overview shows the totals and the coverage of the report', async ({ page }) => {
  const { totals, coverage } = replay.report;
  await page.goto(`/replays/${replay.replay.id}/overview`);

  await expect(main(page)).toContainText(
    `${counted(totals.matched)} of ${counted(totals.runs)} runs`,
  );
  await expect(
    main(page).getByRole('img', {
      name: `All runs by verdict: ${counted(totals.matched)} Match, ${counted(totals.mismatch)} Mismatch, ${counted(totals.expectedMismatch)} Expected mismatch`,
    }),
  ).toBeVisible();
  if (coverage.status !== 'measured') throw new Error('the replay measured no coverage');
  await expect(main(page).getByRole('region', { name: 'Coverage' })).toContainText(
    `Missed ${counted(coverage.lines.missed)}`,
  );
});

test('Not a Match lists every group of the report and shows the differences and example runs of one', async ({
  page,
}) => {
  const { groups } = replay.report;
  const bug = groups.find((group) => group.reason.detail === 'state:/lines/*/status');
  await page.goto(`/replays/${replay.replay.id}/overview`);

  await tab(page, 'Not a Match').click();
  const list = page.getByRole('region', { name: 'Groups' }).getByRole('list');
  await expect(list.getByRole('listitem')).toHaveCount(groups.length);
  await list.getByRole('link', { name: /^Mismatch: state:\/lines\/\*\/status difference/ }).click();

  const detail = page.getByRole('region', { name: 'state:/lines/*/status', exact: true });
  await expect(detail).toContainText(`Runs${counted(bug?.runs ?? 0)}`);
  await expect(
    detail.getByRole('row', { name: 'state:/lines/*/status changed The value differs' }),
  ).toBeVisible();
  await expect(detail).toContainText(bug?.examples[0]?.runId ?? 'no example');
});

test('Coverage lists every measured file and shows the source of one with its lines marked', async ({
  page,
}) => {
  const { coverage } = replay.report;
  if (coverage.status !== 'measured') throw new Error('the replay measured no coverage');
  const file = coverage.files.find(({ path }) => path.endsWith('/LineAllocation.scala'));
  const coveredLine = file?.coveredLines[0]?.first ?? 0;
  const gap = file?.gaps[0];
  await page.goto(`/replays/${replay.replay.id}/coverage`);

  const files = page.getByRole('region', { name: 'Files' }).getByRole('list');
  await expect(files.getByRole('listitem')).toHaveCount(coverage.files.length);
  await files.getByRole('link', { name: /^LineAllocation\.scala/ }).click();

  const lines = page
    .getByRole('list', { name: 'Source with coverage marks' })
    .getByRole('listitem');
  await expect(lines.first()).toHaveText(/package com\.example\.allocation/);
  await expect(lines.nth(coveredLine - 1)).toHaveText(
    new RegExp(`(?<!partly )covered\\s*${coveredLine}\\D`),
  );
  await expect(lines.nth((gap?.lines.first ?? 0) - 1)).toHaveText(
    new RegExp(`${gap?.kind}\\s*${gap?.lines.first}\\D`),
  );
  await expect(page).toHaveURL(/file=com%2Fexample%2Fallocation%2FLineAllocation\.scala/);
});

test('Coverage tints a covered source line green and leaves a line with nothing to run plain', async ({
  page,
}) => {
  const { coverage } = replay.report;
  if (coverage.status !== 'measured') throw new Error('the replay measured no coverage');
  const file = coverage.files.find(({ path }) => path.endsWith('/LineAllocation.scala'));
  const coveredLine = file?.coveredLines[0]?.first ?? 0;
  await page.goto(`/replays/${replay.replay.id}/coverage?file=${file?.path}`);

  const lines = page
    .getByRole('list', { name: 'Source with coverage marks' })
    .getByRole('listitem');
  await expect(lines.nth(coveredLine - 1)).toHaveCSS('background-color', greenTint);
  await expect(lines.first()).toHaveCSS('background-color', 'rgba(0, 0, 0, 0)');
});

test('Rules lists every rule of the adapter with the runs it applied to', async ({ page }) => {
  await page.goto(`/replays/${replay.replay.id}/rules`);

  const table = page.getByRole('table', { name: 'Rules and the runs they applied to' });
  for (const { rule, runs } of replay.report.rules) {
    // A proposed rule changes no verdict: its count is the runs it would cover once approved.
    const [status, applied] = rule.approved
      ? ['Approved', counted(runs)]
      : ['Proposed', `Would cover ${counted(runs)}`];
    await expect(
      table.getByRole('row', {
        name: `${rule.kind} ${status} ${rule.pattern} ${rule.why} ${applied}`,
        exact: true,
      }),
    ).toBeVisible();
  }
});

test('Hours lists every hour with its runs and shows the attempts of one', async ({ page }) => {
  const { hours, totals } = replay.report;
  await page.goto(`/replays/${replay.replay.id}/hours`);

  const table = page.getByRole('table', { name: 'Every hour of the replay' });
  await expect(table.getByRole('row', { name: /Finished/ })).toHaveCount(hours.length);
  await expect(table.getByRole('row', { name: /^3 hours 3 finished/ })).toContainText(
    counted(totals.runs),
  );
  await table.getByRole('link', { name: '1 Dec 02:00' }).click();

  const attempts = page.getByRole('region', { name: 'Attempts at 1 Dec 02:00' });
  await expect(attempts.getByRole('listitem')).toContainText(/Attempt 1\s*Saved/);
  await expect(page).toHaveURL(/hour=2026120102/);
});

test('a link to a tab with a filter opens that tab with the filter applied', async ({ page }) => {
  const expected = replay.report.groups.filter((group) => group.verdict === 'expected mismatch');
  await page.goto(`/replays/${replay.replay.id}/not-a-match?verdict=expected+mismatch`);

  const groups = page.getByRole('region', { name: 'Groups' });
  await expect(
    groups.getByRole('button', { name: /^Expected mismatch/, pressed: true }),
  ).toBeVisible();
  await expect(groups.getByRole('list').getByRole('listitem')).toHaveCount(expected.length);
  await expect(groups.getByRole('list').getByRole('link')).toHaveAccessibleName(
    /^Expected mismatch:/,
  );
});

test('Replay again fills the form from a replay without coverage and turns coverage on', async ({
  page,
}) => {
  const withoutCoverage = await replayed(tool1, {
    image: tags.v1,
    handler: 'release-order',
    ...cleanHours,
    coverage: false,
  });
  await page.goto(`/replays/${withoutCoverage.replay.id}/overview`);

  await expect(main(page)).toContainText('Coverage off');
  await main(page).getByRole('link', { name: 'Replay again', exact: true }).click();

  const settings = page.getByRole('region', { name: 'Replay settings' });
  await expect(page.getByRole('heading', { name: 'Replay again' })).toBeVisible();
  await expect(
    settings.getByRole('button', { name: `Image ${withoutCoverage.replay.image.commit}` }),
  ).toBeVisible();
  await expect(settings.getByRole('button', { name: 'Handler release-order' })).toBeVisible();
  await expect(settings.getByLabel('Start date')).toHaveValue('2026-12-01');
  await expect(settings.getByLabel('Start hour')).toHaveValue('0');
  await expect(settings.getByLabel('End hour')).toHaveValue('3');
  await expect(settings.getByRole('checkbox', { name: /^Measure coverage/ })).toBeChecked();
  await expect(page.getByRole('button', { name: 'Start replay' })).toBeEnabled();
});
