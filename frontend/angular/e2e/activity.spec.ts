import { test, expect, login, REAL_BACKEND } from './fixtures';

test.describe('Activity', () => {
  test('shows notifications on a timeline', async ({ page }) => {
    await login(page);
    await expect(page).toHaveURL(/\/customers$/);

    await page.getByRole('link', { name: 'Activity' }).click();

    await expect(page).toHaveURL(/\/activity$/);
    await expect(page.getByRole('heading', { name: 'Activity' })).toBeVisible();
    const items = page.getByTestId('notification-item');
    if (REAL_BACKEND) {
      await expect(items.first()).toBeVisible();
    } else {
      await expect(items).toHaveCount(2);
      // Newest first
      await expect(items.first()).toContainText('Your profile was updated');
      await expect(items.first()).toHaveAttribute('data-type', 'PROFILE_UPDATED');
      await expect(items.first()).toContainText('Updated');
      await expect(items.nth(1)).toContainText('Welcome to Amigoscode');
      await expect(items.nth(1)).toHaveAttribute('data-type', 'WELCOME');
      await expect(items.nth(1)).toContainText('Registered');
    }
  });

  test('sends the Bearer token to the notification API', async ({ page }) => {
    test.skip(REAL_BACKEND, 'Only meaningful with the mocked backend');
    await login(page);
    await expect(page).toHaveURL(/\/customers$/);

    const request = page.waitForRequest('**/api/v1/notifications**');
    await page.getByRole('link', { name: 'Activity' }).click();

    expect((await request).headers()['authorization']).toMatch(/^Bearer .+\..+\..+/);
  });
});
