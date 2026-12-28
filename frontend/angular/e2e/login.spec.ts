import { test, expect, login, customers, REAL_BACKEND } from './fixtures';

test.describe('Login', () => {
  test('renders the sign-in form', async ({ page }) => {
    await page.goto('/');

    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in to your account' })).toBeVisible();
    await expect(page.getByLabel('Email')).toBeVisible();
    await expect(page.getByLabel('Password')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Login' })).toBeDisabled();
  });

  test('shows an error for wrong credentials', async ({ page }) => {
    await login(page, 'jane@amigoscode.com', 'definitely-wrong-password');

    await expect(page.getByTestId('login-error')).toContainText('Login and / or password is incorrect');
    await expect(page).toHaveURL(/\/login$/);
  });

  test('logs in and shows the customer cards', async ({ page }) => {
    await login(page);

    await expect(page).toHaveURL(/\/customers$/);
    await expect(page.getByRole('button', { name: 'Create customer' })).toBeVisible();
    const cards = page.getByTestId('customer-card');
    if (REAL_BACKEND) {
      await expect(cards.first()).toBeVisible();
    } else {
      await expect(cards).toHaveCount(customers.length);
      await expect(cards.first()).toContainText('Jane Doe');
      await expect(cards.nth(1)).toContainText('john@amigoscode.com');
    }
  });

  test('redirects anonymous users from /customers to /login', async ({ page }) => {
    await page.goto('/customers');
    await expect(page).toHaveURL(/\/login$/);
  });
});
