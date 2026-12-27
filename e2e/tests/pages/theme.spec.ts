import type { Page } from '@playwright/test';
import { expect, test } from '../../src/pages';

const theme = (page: Page) => page.getByRole('document');

const coloursOf = (page: Page) =>
  page.evaluate(() => {
    const { backgroundColor, color } = getComputedStyle(document.body);
    return { background: backgroundColor, text: color };
  });

test('the theme switch turns the pages dark, and they are still dark after a reload', async ({
  page,
}) => {
  await page.goto('/replays');
  await expect(theme(page)).toHaveAttribute('data-theme', 'light');

  await page.getByRole('button', { name: 'Switch to dark theme' }).click();
  await expect(theme(page)).toHaveAttribute('data-theme', 'dark');
  await page.reload();

  await expect(theme(page)).toHaveAttribute('data-theme', 'dark');
  await expect(page.getByRole('button', { name: 'Switch to light theme' })).toBeVisible();
});

test('the dark theme has another background and another text colour than the light one', async ({
  page,
}) => {
  await page.goto('/replays');
  await expect(theme(page)).toHaveAttribute('data-theme', 'light');
  const light = await coloursOf(page);

  await page.getByRole('button', { name: 'Switch to dark theme' }).click();
  await expect(theme(page)).toHaveAttribute('data-theme', 'dark');
  const dark = await coloursOf(page);

  expect(dark.background).not.toBe(light.background);
  expect(dark.text).not.toBe(light.text);
});

test('until a theme is picked the pages follow the setting of the system', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/replays');
  await expect(theme(page)).toHaveAttribute('data-theme', 'dark');

  await page.emulateMedia({ colorScheme: 'light' });

  await expect(theme(page)).toHaveAttribute('data-theme', 'light');
});
