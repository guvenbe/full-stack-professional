import { test as base, expect, Page } from '@playwright/test';

export const REAL_BACKEND = process.env['E2E_REAL_BACKEND'] === 'true';
export const USERNAME = process.env['E2E_USERNAME'] ?? 'jane@amigoscode.com';
export const PASSWORD = process.env['E2E_PASSWORD'] ?? 'password';

/** Unsigned JWT, valid for an hour - enough for the client-side expiry check in accessGuard. */
export function fakeJwt(sub = USERNAME): string {
  const enc = (o: unknown) => Buffer.from(JSON.stringify(o)).toString('base64url');
  return `${enc({ alg: 'HS256' })}.${enc({ sub, exp: Math.floor(Date.now() / 1000) + 3600 })}.sig`;
}

export const customers = [
  { id: 1, name: 'Jane Doe', email: 'jane@amigoscode.com', age: 30, gender: 'FEMALE', roles: ['ROLE_USER'], username: 'jane@amigoscode.com' },
  { id: 2, name: 'John Smith', email: 'john@amigoscode.com', age: 42, gender: 'MALE', roles: ['ROLE_USER'], username: 'john@amigoscode.com' }
];

// `type` uses notification-service's NotificationType (WELCOME / PROFILE_UPDATED / GOODBYE),
// the same values as contracts/notification-response.example.json - not the Kafka event types.
export const notifications = [
  {
    id: 1, eventId: 'e-1', customerId: 1, recipientEmail: 'jane@amigoscode.com', recipientName: 'Jane Doe',
    type: 'WELCOME', subject: 'Welcome to Amigoscode', message: 'Thanks for signing up, Jane!',
    sentAt: '2026-12-01T09:00:00Z'
  },
  {
    id: 2, eventId: 'e-2', customerId: 1, recipientEmail: 'jane@amigoscode.com', recipientName: 'Jane Doe',
    type: 'PROFILE_UPDATED', subject: 'Your profile was updated', message: 'Your age changed to 31.',
    sentAt: '2026-12-02T09:00:00Z'
  }
];

/** Installs page.route() mocks for the customer API (:8080) and notification API (:8081). */
async function mockApi(page: Page): Promise<void> {
  await page.route('**/api/v1/auth/login', async route => {
    const { username, password } = route.request().postDataJSON();
    if (username === USERNAME && password === PASSWORD) {
      await route.fulfill({ json: { token: fakeJwt(username), customerDTO: customers[0] } });
    } else {
      await route.fulfill({ status: 401, json: { message: 'Bad credentials', statusCode: 401 } });
    }
  });
  await page.route('**/api/v1/customers', route => route.fulfill({ json: customers }));
  await page.route('**/api/v1/notifications**', route =>
    route.fulfill({ json: { content: notifications, totalElements: notifications.length } })
  );
}

export const test = base.extend<{ api: void }>({
  api: [
    async ({ page }, use) => {
      if (!REAL_BACKEND) {
        await mockApi(page);
      }
      await use();
    },
    { auto: true }
  ]
});

/** Fills the login form via accessible labels and submits it. */
export async function login(page: Page, username = USERNAME, password = PASSWORD): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Email').fill(username);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: 'Login' }).click();
}

export { expect };
