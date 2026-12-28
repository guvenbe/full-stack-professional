import { defineConfig, devices } from '@playwright/test';

/**
 * E2E_BASE_URL  - where the app runs. Unset => Playwright starts `ng serve` on :4200 for you.
 * E2E_REAL_BACKEND=true - don't mock the APIs with page.route(); talk to the real full stack
 *                  (then also set E2E_USERNAME / E2E_PASSWORD for an existing customer).
 */
const externalBaseUrl = process.env['E2E_BASE_URL'];
const baseURL = externalBaseUrl ?? 'http://localhost:4200';

export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: process.env['CI'] ? 1 : 0,
  reporter: process.env['CI'] ? [['github'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL,
    trace: 'on-first-retry'
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: externalBaseUrl
    ? undefined
    : {
        command: 'npm start -- --port 4200',
        url: 'http://localhost:4200',
        reuseExistingServer: !process.env['CI'],
        timeout: 120_000
      }
});
