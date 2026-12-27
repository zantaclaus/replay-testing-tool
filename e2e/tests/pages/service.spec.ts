import { expect, test } from '../../src/pages';

test('Service shows each dependency as OK and the queue of two instances', async ({ page }) => {
  await page.goto('/service');

  await expect(page.getByRole('region', { name: 'Readiness' })).toContainText(
    /Database.*OK.*Registry.*OK.*Bucket.*OK/,
  );
  await expect(page.getByRole('region', { name: 'Queue' })).toContainText('of 4 workers busy');
});
