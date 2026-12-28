// MSW request handlers = a fake backend shared by every test.
// Individual tests override a handler with `server.use(...)` for error/empty cases.
import { http, HttpResponse } from 'msw';
import { makeJwt } from './jwt.js';

export const API = import.meta.env.VITE_API_BASE_URL;                       // http://localhost:8080
export const NOTIFICATION_API = import.meta.env.VITE_NOTIFICATION_API_BASE_URL; // http://localhost:8081

export const customers = [
    { id: 1, name: 'Jamila', email: 'jamila@amigoscode.com', age: 22, gender: 'FEMALE' },
    { id: 2, name: 'Ali', email: 'ali@amigoscode.com', age: 30, gender: 'MALE' },
];

// Notification-service responses come from ONE shared fixture at the repo root,
// also used by the Angular specs, so both frontends test against the same shape.
// It mirrors notification-service's NotificationResponse record + NotificationType enum.
// Next step: replace this hand-written fixture with a consumer-driven contract
// (Pact, or Spring Cloud Contract stubs) verified against the real service in CI.
import notificationFixture from '../../../../contracts/notification-response.example.json';

export const notifications = notificationFixture;

export const handlers = [
    http.post(`${API}/api/v1/auth/login`, async ({ request }) => {
        const { username, password } = await request.json();
        if (password !== 'password') {
            return HttpResponse.json({ message: 'Bad credentials' }, { status: 401 });
        }
        return HttpResponse.json(
            { token: 'ignored', customerDTO: { email: username } },
            { headers: { Authorization: makeJwt({ sub: username }) } }
        );
    }),

    http.get(`${API}/api/v1/customers`, () => HttpResponse.json(customers)),

    http.post(`${API}/api/v1/customers`, async ({ request }) => {
        const body = await request.json();
        return new HttpResponse(null, {
            status: 201,
            headers: { Authorization: makeJwt({ sub: body.email }) },
        });
    }),

    http.put(`${API}/api/v1/customers/:id`, () => new HttpResponse(null, { status: 200 })),
    http.delete(`${API}/api/v1/customers/:id`, () => new HttpResponse(null, { status: 200 })),
    http.post(`${API}/api/v1/customers/:id/profile-image`, () => new HttpResponse(null, { status: 200 })),

    http.get(`${NOTIFICATION_API}/api/v1/notifications`, () => HttpResponse.json(notifications)),
];
