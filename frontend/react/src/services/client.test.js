import { describe, expect, it } from 'vitest';
import { File as NodeFile } from 'node:buffer';
import { http, HttpResponse } from 'msw';
import { server } from '../test/server.js';
import { API, customers } from '../test/handlers.js';
import {
    customerProfilePictureUrl,
    deleteCustomer,
    getCustomers,
    login,
    saveCustomer,
    updateCustomer,
    uploadCustomerProfilePicture,
} from './client.js';

describe('client.js (customer API)', () => {
    it('getCustomers returns the list and sends the bearer token', async () => {
        localStorage.setItem('access_token', 'abc.def.ghi');
        let authHeader;
        server.use(
            http.get(`${API}/api/v1/customers`, ({ request }) => {
                authHeader = request.headers.get('Authorization');
                return HttpResponse.json(customers);
            })
        );

        const res = await getCustomers();

        expect(res.status).toBe(200);
        expect(res.data).toHaveLength(2);
        expect(authHeader).toBe('Bearer abc.def.ghi');
    });

    it('saveCustomer POSTs the body without auth (signup is public)', async () => {
        let received, authHeader;
        server.use(
            http.post(`${API}/api/v1/customers`, async ({ request }) => {
                received = await request.json();
                authHeader = request.headers.get('Authorization');
                return new HttpResponse(null, { status: 201, headers: { Authorization: 'tok' } });
            })
        );

        const res = await saveCustomer({ name: 'Jane', email: 'jane@x.com' });

        expect(res.status).toBe(201);
        expect(res.headers.authorization).toBe('tok');
        expect(received).toEqual({ name: 'Jane', email: 'jane@x.com' });
        expect(authHeader).toBeNull();
    });

    it('updateCustomer PUTs to /customers/:id', async () => {
        let params, body;
        server.use(
            http.put(`${API}/api/v1/customers/:id`, async ({ request, params: p }) => {
                params = p;
                body = await request.json();
                return HttpResponse.json({});
            })
        );

        await updateCustomer(7, { age: 40 });

        expect(params.id).toBe('7');
        expect(body).toEqual({ age: 40 });
    });

    it('deleteCustomer DELETEs /customers/:id', async () => {
        let deletedId;
        server.use(
            http.delete(`${API}/api/v1/customers/:id`, ({ params }) => {
                deletedId = params.id;
                return new HttpResponse(null, { status: 204 });
            })
        );

        const res = await deleteCustomer(42);

        expect(res.status).toBe(204);
        expect(deletedId).toBe('42');
    });

    it('login returns the JWT in the Authorization response header', async () => {
        const res = await login({ username: 'jamila@amigoscode.com', password: 'password' });
        expect(res.headers.authorization).toMatch(/^[\w-]+\.[\w-]+\.[\w-]+$/);
    });

    it('login rejects with the server message on 401', async () => {
        await expect(login({ username: 'a@b.com', password: 'wrong' }))
            .rejects.toMatchObject({ response: { status: 401, data: { message: 'Bad credentials' } } });
    });

    it('uploadCustomerProfilePicture sends multipart form data', async () => {
        let body, contentType;
        server.use(
            http.post(`${API}/api/v1/customers/:id/profile-image`, async ({ request }) => {
                contentType = request.headers.get('Content-Type');
                // read the raw multipart body (undici's request.formData() parser
                // trips over jsdom's global File class inside the jsdom environment)
                body = await request.text();
                return new HttpResponse(null, { status: 200 });
            })
        );
        // Workaround: Vitest 5.1.2 can't read the bytes of a *jsdom* Blob/File with jsdom 31
        // ("Vitest cannot read the bytes of a jsdom Blob"). Use Node's native FormData/File here;
        // Node's FormData is reachable through Node's Response (jsdom has no fetch API).
        const NodeFormData = (await new Response(new URLSearchParams('x=1')).formData()).constructor;
        const formData = new NodeFormData();
        formData.append('file', new NodeFile(['img'], 'me.png', { type: 'image/png' }));

        await uploadCustomerProfilePicture(1, formData);

        expect(contentType).toMatch(/^multipart\/form-data; boundary=/);
        expect(body).toContain('name="file"; filename="me.png"');
        expect(body).toContain('Content-Type: image/png');
        expect(body).toContain('img');
    });

    it('customerProfilePictureUrl builds the image URL', () => {
        expect(customerProfilePictureUrl(5)).toBe(`${API}/api/v1/customers/5/profile-image`);
    });
});
