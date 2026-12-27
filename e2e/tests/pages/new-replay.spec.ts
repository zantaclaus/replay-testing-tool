import type { Page } from '@playwright/test';
import { cleanHours } from '../../src/data';
import { expect, test } from '../../src/pages';
import { tags } from '../../src/planted';
import { tool1 } from '../../src/tools';

const settings = (page: Page) => page.getByRole('region', { name: 'Replay settings' });

test('the Image list offers every pull request image, and the one picked is looked up', async ({
  page,
}) => {
  const { pin } = await tool1.image(tags.v1);
  await page.goto('/replays/new');

  await settings(page)
    .getByRole('button', { name: /^Image/ })
    .click();
  const images = settings(page).getByRole('listbox', { name: 'Image' }).getByRole('option');
  await expect(images).toHaveCount(Object.keys(tags).length);
  await images.filter({ hasText: tags.v1 }).click();

  await expect(settings(page).getByRole('button', { name: `Image ${tags.v1}` })).toBeVisible();
  await expect(settings(page)).toContainText(`Image of ${pin.commit.slice(0, 8)} found`);
});

test('a commit typed into the Image search can be picked though no pull request image is named so', async ({
  page,
}) => {
  const { commit } = (await tool1.image(tags.v2)).pin;
  await page.goto('/replays/new');

  await settings(page)
    .getByRole('button', { name: /^Image/ })
    .click();
  await settings(page).getByRole('combobox', { name: 'Search images' }).fill(commit);
  await settings(page)
    .getByRole('option', { name: `Use commit ${commit}` })
    .click();

  await expect(settings(page).getByRole('button', { name: `Image ${commit}` })).toBeVisible();
  await expect(settings(page)).toContainText(`Image of ${commit.slice(0, 8)} found`);
});

test('a commit the registry has no image for is named as unknown, and no replay can be started', async ({
  page,
}) => {
  const unknown = 'deadbeef'.repeat(5);
  await page.goto('/replays/new');

  await settings(page)
    .getByRole('button', { name: /^Image/ })
    .click();
  await settings(page).getByRole('combobox', { name: 'Search images' }).fill(unknown);
  await settings(page)
    .getByRole('option', { name: `Use commit ${unknown}` })
    .click();

  await expect(settings(page).getByRole('alert')).toHaveText(
    'The registry has no image for this reference.',
  );
  await expect(page.getByRole('button', { name: 'Start replay' })).toBeDisabled();
});

test('New replay starts a replay of the picked image, handler and hours, and the page follows it to its report', async ({
  page,
}) => {
  await page.goto('/replays/new');
  await settings(page)
    .getByRole('button', { name: /^Image/ })
    .click();
  await settings(page)
    .getByRole('option', { name: /^PR-2 / })
    .click();
  await settings(page)
    .getByRole('button', { name: /^Handler/ })
    .click();
  await settings(page).getByRole('option', { name: 'allocate-order' }).click();
  await settings(page).getByLabel('Start date').fill('2026-12-01');
  await settings(page).getByLabel('Start hour').selectOption('00:00');
  await settings(page).getByLabel('End date').fill('2026-12-01');
  await settings(page).getByLabel('End hour').selectOption('03:00');
  await expect(settings(page).getByRole('checkbox', { name: /^Measure coverage/ })).toBeChecked();

  await page.getByRole('button', { name: 'Start replay' }).click();

  await expect(
    page.getByRole('navigation', { name: 'Report' }).getByRole('link', { name: 'Overview' }),
  ).toBeVisible({ timeout: 60_000 });
  const id = /\/replays\/([0-9a-f-]{36})\//.exec(page.url())?.[1] ?? '';
  const { replay } = await tool1.replay(id);
  expect(replay).toMatchObject({ ...cleanHours, coverage: true, status: 'done' });
  expect(replay.image).toEqual((await tool1.image(tags.v2)).pin);
  await expect(page.getByRole('main').getByRole('heading', { level: 1 })).toContainText(
    'allocate-order on',
  );
});
