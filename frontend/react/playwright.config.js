// @ts-check
import { defineConfig, devices } from '@playwright/test';

/**
 * Two ways to run the same specs:
 *
 *  1. Default (mocked):  npm run e2e
 *     Starts the Vite dev server (webServer below) and every spec mocks the
 *     backend with page.route() - no Spring Boot, Kafka or Postgres needed.
 *
 *  2. Full stack:        E2E_FULLSTACK=1 npm run e2e -- --grep @fullstack
 *     Runs only specs tagged @fullstack against real services
 *     (backend :8080, notification-service :8081). Point E2E_BASE_URL at an
 *     already running frontend (e.g. the docker-compose one) to skip webServer.
 */
const PORT = Number(process.env.E2E_PORT ?? 5173);
const baseURL = process.env.E2E_BASE_URL ?? `http://localhost:${PORT}`;
const fullstack = process.env.E2E_FULLSTACK === '1';

export default defineConfig({
    testDir: './e2e',
    fullyParallel: true,
    forbidOnly: !!process.env.CI,
    retries: process.env.CI ? 2 : 0,
    reporter: process.env.CI ? [['github'], ['html', { open: 'never' }]] : [['list'], ['html', { open: 'never' }]],
    // @fullstack specs need real services: excluded unless E2E_FULLSTACK=1
    grepInvert: fullstack ? undefined : /@fullstack/,
    timeout: fullstack ? 90_000 : 30_000,
    use: {
        baseURL,
        trace: 'on-first-retry',
        screenshot: 'only-on-failure',
    },
    projects: [
        { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    ],
    // Only start Vite when we are NOT pointed at an existing deployment
    webServer: process.env.E2E_BASE_URL
        ? undefined
        : {
            command: `npm run dev -- --port ${PORT} --strictPort`,
            url: baseURL,
            reuseExistingServer: !process.env.CI,
            timeout: 120_000,
        },
});
