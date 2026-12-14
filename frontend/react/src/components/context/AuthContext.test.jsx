import { describe, expect, it } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import AuthProvider, { useAuth } from './AuthContext.jsx';
import { loginAs, makeJwt } from '../../test/jwt.js';

// renderHook lets us test a hook (and its provider) without writing a fake component
const renderAuth = () => renderHook(() => useAuth(), { wrapper: AuthProvider });

describe('AuthContext', () => {
    it('starts logged out when there is no token', () => {
        const { result } = renderAuth();
        expect(result.current.customer).toBeNull();
        expect(result.current.isCustomerAuthenticated()).toBe(false);
    });

    it('restores the customer from a token already in localStorage', () => {
        loginAs({ sub: 'ali@amigoscode.com', scopes: ['ROLE_ADMIN'] });
        const { result } = renderAuth();
        expect(result.current.customer).toEqual({ username: 'ali@amigoscode.com', roles: ['ROLE_ADMIN'] });
        expect(result.current.isCustomerAuthenticated()).toBe(true);
    });

    it('login stores the token from the Authorization header and sets the customer', async () => {
        const { result } = renderAuth();

        await act(() => result.current.login({ username: 'jamila@amigoscode.com', password: 'password' }));

        expect(localStorage.getItem('access_token')).toMatch(/\./);
        await waitFor(() =>
            expect(result.current.customer?.username).toBe('jamila@amigoscode.com')
        );
    });

    it('login rejects and stores nothing on bad credentials', async () => {
        const { result } = renderAuth();
        await expect(
            act(() => result.current.login({ username: 'jamila@amigoscode.com', password: 'nope' }))
        ).rejects.toMatchObject({ response: { status: 401 } });
        expect(localStorage.getItem('access_token')).toBeNull();
        expect(result.current.customer).toBeNull();
    });

    it('logOut clears the token and the customer', () => {
        loginAs();
        const { result } = renderAuth();
        expect(result.current.customer).not.toBeNull();

        act(() => result.current.logOut());

        expect(localStorage.getItem('access_token')).toBeNull();
        expect(result.current.customer).toBeNull();
    });

    it('treats an expired token as logged out and removes it', () => {
        localStorage.setItem('access_token', makeJwt({ expiresInSeconds: -60 }));
        const { result } = renderAuth();

        let authenticated;
        act(() => { authenticated = result.current.isCustomerAuthenticated(); });

        expect(authenticated).toBe(false);
        expect(localStorage.getItem('access_token')).toBeNull();
    });

    it('does not crash on a malformed token', () => {
        localStorage.setItem('access_token', 'not-a-jwt');
        const { result } = renderAuth();
        expect(result.current.customer).toBeNull();
        act(() => { expect(result.current.isCustomerAuthenticated()).toBe(false); });
    });
});
