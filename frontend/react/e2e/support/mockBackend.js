// A tiny in-memory fake of backend (:8080) + notification-service (:8081),
// installed with page.route(). Requests never leave the browser.

const corsHeaders = {
    'Access-Control-Allow-Origin': '*',
    // NB: "*" does not cover Authorization - list it explicitly
    'Access-Control-Allow-Headers': 'Authorization, Content-Type',
    'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS',
    // let JS read the JWT from the response header
    'Access-Control-Expose-Headers': 'Authorization',
};

const base64Url = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');

export const fakeJwt = (sub) => {
    const now = Math.floor(Date.now() / 1000);
    return `${base64Url({ alg: 'HS256' })}.${base64Url({ sub, scopes: ['ROLE_USER'], iat: now, exp: now + 3600 })}.sig`;
};

/**
 * @param {import('@playwright/test').Page} page
 * @param {{ customers?: any[], password?: string }} [options]
 */
export async function mockBackend(page, { customers = [], password = 'password' } = {}) {
    const state = {
        customers: [...customers],
        notifications: [],
        nextId: customers.length + 1,
    };

    const json = (route, body, status = 200, headers = {}) =>
        route.fulfill({
            status,
            contentType: 'application/json',
            headers: { ...corsHeaders, ...headers },
            body: body === undefined ? '' : JSON.stringify(body),
        });

    const addNotification = (type, customer, subject) => {
        state.notifications.push({
            id: state.notifications.length + 1,
            eventId: `evt-${Date.now()}`,
            customerId: customer.id,
            recipientEmail: customer.email,
            recipientName: customer.name,
            type,
            subject,
            message: `${type} for ${customer.name}`,
            sentAt: new Date().toISOString(),
        });
    };

    // Matches both http://localhost:8080/api/v1/... and http://localhost:8081/api/v1/...
    await page.route(/\/api\/v1\//, async (route) => {
        const request = route.request();
        const method = request.method();
        const { pathname } = new URL(request.url());

        // CORS preflight (POST with JSON / requests with an Authorization header)
        if (method === 'OPTIONS') {
            return route.fulfill({ status: 204, headers: corsHeaders });
        }

        if (pathname === '/api/v1/auth/login' && method === 'POST') {
            const { username, password: pw } = request.postDataJSON();
            const exists = state.customers.some(c => c.email === username);
            if (!exists || pw !== password) {
                return json(route, { message: 'Bad credentials' }, 401);
            }
            return json(route, { token: 'x' }, 200, { Authorization: fakeJwt(username) });
        }

        if (pathname === '/api/v1/customers' && method === 'POST') {
            const body = request.postDataJSON();
            const customer = { id: state.nextId++, ...body };
            delete customer.password;
            state.customers.push(customer);
            // notification-service's NotificationType: WELCOME / PROFILE_UPDATED / GOODBYE
            // (contracts/notification-response.example.json), not the Kafka event type.
            addNotification('WELCOME', customer, `Welcome to Amigoscode, ${customer.name}!`);
            return json(route, undefined, 201, { Authorization: fakeJwt(customer.email) });
        }

        if (pathname === '/api/v1/customers' && method === 'GET') {
            return json(route, state.customers);
        }

        if (/^\/api\/v1\/customers\/\d+\/profile-image$/.test(pathname)) {
            return route.fulfill({ status: 404, headers: corsHeaders });
        }

        if (pathname === '/api/v1/notifications' && method === 'GET') {
            return json(route, state.notifications);
        }

        return json(route, { message: `No mock for ${method} ${pathname}` }, 404);
    });

    return state;
}
