import type { Page } from '@playwright/test';
import { anomalousHour, hourWithoutExport } from '../../src/data';
import { expect, test } from '../../src/pages';
import { tags } from '../../src/planted';
import {
  instancesThatSaved,
  replayed,
  stopped,
  threeDayReplay,
  whileRunning,
} from '../../src/replays';
import { tool1 } from '../../src/tools';

const main = (page: Page) => page.getByRole('main');
const tabs = (page: Page) => page.getByRole('navigation', { name: 'Report' }).getByRole('link');

test.describe('with a replay running', () => {
  let id: string;

  test.beforeEach(async () => {
    id = await tool1.startReplay(threeDayReplay);
    await whileRunning(
      'an hour saved',
      tool1,
      id,
      (timings) => instancesThatSaved(timings).size > 0,
    );
  });

  test.afterEach(async () => {
    await stopped(tool1, id);
  });

  test('Stop on its page ends the replay, and the page goes on to the report of the hours that finished', async ({
    page,
  }) => {
    await page.goto(`/replays/${id}/overview`);

    await main(page).getByRole('button', { name: 'Stop' }).click();
    await page
      .getByRole('alertdialog', { name: 'Stop this replay?' })
      .getByRole('button', { name: 'Stop replay' })
      .click();

    await expect(tabs(page).filter({ hasText: 'Overview' })).toBeVisible({ timeout: 30_000 });
    await expect(main(page).getByRole('note')).toContainText(/Stopped: \d+ of 72 hours finished/);
    await expect(main(page).getByRole('note')).toContainText(
      'The report speaks for the hours that finished before Stop.',
    );
  });
});

test('a replay with a failed hour says that its report is partial and leads to the hour and why it failed', async ({
  page,
}) => {
  const { replay } = await replayed(tool1, {
    image: tags.v1,
    handler: 'allocate-order',
    from: anomalousHour,
    to: hourWithoutExport,
  });
  await page.goto(`/replays/${replay.id}/overview`);

  await expect(main(page).getByRole('note')).toContainText('Partial report: 1 of 2 hours failed');
  await main(page).getByRole('link', { name: 'See the failed hours' }).click();

  const failed = page
    .getByRole('table', { name: 'Every hour of the replay' })
    .getByRole('row', { name: /^1 Dec 14:00/ });
  await expect(failed).toContainText('No export');
  await expect(page).toHaveURL(/show=failed/);
});
