// Runs against the REAL stack: backend (:8080) -> Kafka -> notification-service (:8081).
// Skipped unless E2E_FULLSTACK=1. Example:
//   docker compose up -d
//   E2E_FULLSTACK=1 npm run e2e -- --grep @fullstack
//   E2E_FULLSTACK=1 E2E_BASE_URL=http://localhost:3000 npm run e2e -- --grep @fullstack
import { expect, test } from '@playwright/test';

test.skip(process.env.E2E_FULLSTACK !== '1', 'set E2E_FULLSTACK=1 to run against the real backend');

test('register a real customer and see the WELCOME notification in Activity', { tag: '@fullstack' }, async ({ page }) => {
    const unique = Date.now();
    const customer = {
        name: `E2E ${String(unique).slice(-6)}`,      // name max 15 chars
        email: `e2e.${unique}@amigoscode.com`,
        age: '30',
        password: 'password',
    };

    // 1. register through the UI (POST /api/v1/customers on the real backend)
    await page.goto('/signup');
    await page.getByLabel('Name').fill(customer.name);
    await page.getByLabel('Email Address').fill(customer.email);
    await page.getByLabel('Age').fill(customer.age);
    await page.getByLabel('Password').fill(customer.password);
    await page.getByLabel('Gender').selectOption('MALE');
    await page.getByRole('button', { name: 'Submit' }).click();
    await expect(page.getByRole('heading', { name: 'Dashboard', level: 1 })).toBeVisible();

    // 2. sign out and log in with the new credentials (real JWT from the backend)
    await page.getByTestId('account-menu').click();
    await page.getByRole('menuitem', { name: 'Sign out' }).click();
    await page.getByLabel('Email').fill(customer.email);
    await page.getByLabel('Password').fill(customer.password);
    await page.getByRole('button', { name: 'Login' }).click();
    await expect(page.getByRole('heading', { name: 'Dashboard', level: 1 })).toBeVisible();

    // 3. the event travels backend -> Kafka -> notification-service; the page polls every 5s
    await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Activity' }).click();
    const registered = page
        .getByTestId('notification-item')
        .and(page.locator('[data-type="WELCOME"]'))   // NotificationType from the REST API
        .filter({ hasText: customer.email });
    await expect(registered).toBeVisible({ timeout: 60_000 });
    await expect(registered.getByText('Registered', { exact: true })).toBeVisible();
});
