import type { Page } from '@playwright/test';
import { cleanHours } from '../../src/data';
import { counted, expect, test } from '../../src/pages';
import { tags } from '../../src/planted';
import { replayed } from '../../src/replays';
import { tool1 } from '../../src/tools';

const main = (page: Page) => page.getByRole('main');

test('Replays lists a replay with its status and verdict totals, and the search narrows the list to it', async ({
  page,
}) => {
  const { replay } = await replayed(tool1, {
    image: tags.v2,
    handler: 'allocate-order',
    ...cleanHours,
  });
  const { id, totals } = replay;
  await page.goto('/replays');

  await page.getByRole('searchbox', { name: 'Search replays' }).fill(id.slice(0, 8));

  const rows = page
    .getByRole('table', { name: 'The latest replays, newest first' })
    .getByRole('row');
  await expect(rows).toHaveCount(2);
  await expect(rows.last()).toContainText('Done');
  await expect(
    rows.last().getByRole('img', {
      name: `${counted(totals.matched)} Match, ${counted(totals.expectedMismatch)} Expected mismatch, ${counted(totals.mismatch)} Mismatch`,
    }),
  ).toBeVisible();
  await expect(page).toHaveURL(new RegExp(`q=${id.slice(0, 8)}`));
});

test('the Handler list of Replays is not cut off by its card when no replay matches the search', async ({
  page,
}) => {
  await page.goto('/replays?q=no-such-replay');
  await expect(main(page).getByText('No replay matches these filters.')).toBeVisible();

  await main(page)
    .getByRole('button', { name: /^Handler/ })
    .click();

  // The list ends a few pixels under its last option, which is where a short card would cut it.
  const endOfListIsOnTop = await page
    .getByRole('listbox', { name: 'Handler' })
    .evaluate(({ parentElement: list }) => {
      if (!list) return false;
      const { left, bottom, width } = list.getBoundingClientRect();
      return document.elementFromPoint(left + width / 2, bottom - 2) === list;
    });
  expect(endOfListIsOnTop).toBe(true);
});
