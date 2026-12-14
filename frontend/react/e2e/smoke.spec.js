// Mocked smoke tests - the default `npm run e2e` suite. No backend needed.
import { expect, test } from '@playwright/test';
import { mockBackend } from './support/mockBackend.js';

const jane = {
    name: 'Jane',
    email: 'jane@amigoscode.com',
    age: '25',
    password: 'password',
    gender: 'FEMALE',
};

test.describe('smoke (mocked backend)', () => {
    test('login page renders', async ({ page }) => {
        await mockBackend(page);
        await page.goto('/');

        await expect(page.getByRole('heading', { name: 'Sign in to your account' })).toBeVisible();
        await expect(page.getByLabel('Email')).toBeVisible();
        await expect(page.getByLabel('Password')).toBeVisible();
        // validateOnMount: empty form -> disabled button
        await expect(page.getByRole('button', { name: 'Login' })).toBeDisabled();
        await expect(page.getByRole('link', { name: /signup now/i })).toBeVisible();
    });

    test('protected pages redirect to login', async ({ page }) => {
        await mockBackend(page);
        await page.goto('/dashboard/customers');
        await expect(page).toHaveURL(/\/$/);
        await expect(page.getByRole('heading', { name: 'Sign in to your account' })).toBeVisible();
    });

    test('wrong password shows an error toast', async ({ page }) => {
        await mockBackend(page, { customers: [{ id: 1, name: 'Jane', email: jane.email, age: 25, gender: 'FEMALE' }] });
        await page.goto('/');

        await page.getByLabel('Email').fill(jane.email);
        await page.getByLabel('Password').fill('wrong-password');
        await page.getByRole('button', { name: 'Login' }).click();

        await expect(page.getByTestId('toast').filter({ hasText: 'Bad credentials' })).toBeVisible();
        await expect(page).toHaveURL(/\/$/);
    });

    test('signup -> dashboard -> sign out -> login -> customers & activity', async ({ page }) => {
        await mockBackend(page);

        // 1. sign up
        await page.goto('/');
        await page.getByRole('link', { name: /signup now/i }).click();
        await expect(page.getByRole('heading', { name: 'Register for an account' })).toBeVisible();

        await page.getByLabel('Name').fill(jane.name);
        await page.getByLabel('Email Address').fill(jane.email);
        await page.getByLabel('Age').fill(jane.age);
        await page.getByLabel('Password').fill(jane.password);
        await page.getByLabel('Gender').selectOption(jane.gender);
        await page.getByRole('button', { name: 'Submit' }).click();

        // 2. we are logged in and on the dashboard
        await expect(page).toHaveURL(/\/dashboard$/);
        await expect(page.getByRole('heading', { name: 'Dashboard', level: 1 })).toBeVisible();
        await expect(page.getByTestId('account-menu')).toContainText(jane.email);

        // 3. sign out via the account menu
        await page.getByTestId('account-menu').click();
        await page.getByRole('menuitem', { name: 'Sign out' }).click();
        await expect(page.getByRole('heading', { name: 'Sign in to your account' })).toBeVisible();

        // 4. log back in
        await page.getByLabel('Email').fill(jane.email);
        await page.getByLabel('Password').fill(jane.password);
        await page.getByRole('button', { name: 'Login' }).click();
        await expect(page.getByRole('heading', { name: 'Dashboard', level: 1 })).toBeVisible();

        // 5. the customer list (client-side navigation through the sidebar)
        const nav = page.getByRole('navigation', { name: 'Main navigation' });
        await nav.getByRole('link', { name: 'Customers' }).click();
        const card = page.getByTestId('customer-card').filter({ hasText: jane.email });
        await expect(card).toBeVisible();
        await expect(card.getByRole('heading', { name: jane.name })).toBeVisible();

        // 6. the activity feed shows the registration event
        await nav.getByRole('link', { name: 'Activity' }).click();
        await expect(page.getByRole('heading', { name: 'Activity', level: 1 })).toBeVisible();
        const registered = page
            .getByTestId('notification-item')
            .and(page.locator('[data-type="WELCOME"]'))
            .filter({ hasText: jane.email });
        await expect(registered).toBeVisible();
        await expect(registered.getByText('Registered', { exact: true })).toBeVisible();
    });
});
