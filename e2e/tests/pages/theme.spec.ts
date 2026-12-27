import type { Page } from '@playwright/test';
import { expect, test } from '../../src/pages';

const theme = (page: Page) => page.getByRole('document');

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

test('until a theme is picked the pages follow the setting of the system', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/replays');
  await expect(theme(page)).toHaveAttribute('data-theme', 'dark');

  await page.emulateMedia({ colorScheme: 'light' });

  await expect(theme(page)).toHaveAttribute('data-theme', 'light');
});
