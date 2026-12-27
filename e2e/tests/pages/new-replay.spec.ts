import type { Page } from '@playwright/test';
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
