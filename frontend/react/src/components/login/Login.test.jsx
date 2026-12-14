import { describe, expect, it } from 'vitest';
import { http, HttpResponse } from 'msw';
import { renderWithProviders, screen, waitFor } from '../../test/renderWithProviders.jsx';
import { server } from '../../test/server.js';
import { API } from '../../test/handlers.js';
import Login from './Login.jsx';

const renderLogin = () =>
    renderWithProviders(<Login />, {
        route: '/',
        extraRoutes: [{ path: '/dashboard', element: <h1>Dashboard</h1> }],
    });

describe('<Login>', () => {
    it('renders the form', async () => {
        renderLogin();
        expect(screen.getByRole('heading', { name: /sign in to your account/i })).toBeInTheDocument();
        expect(screen.getByLabelText('Email')).toBeInTheDocument();
        expect(screen.getByLabelText('Password')).toBeInTheDocument();
        expect(screen.getByRole('link', { name: /signup now/i })).toHaveAttribute('href', '/signup');
    });

    it('keeps the Login button disabled until the form is valid', async () => {
        const { user } = renderLogin();
        const button = screen.getByRole('button', { name: 'Login' });

        // validateOnMount -> empty form is invalid from the start
        await waitFor(() => expect(button).toBeDisabled());

        await user.type(screen.getByLabelText('Email'), 'jamila@amigoscode.com');
        await user.type(screen.getByLabelText('Password'), 'password');

        await waitFor(() => expect(button).toBeEnabled());
    });

    it('shows validation messages after the user leaves a field', async () => {
        const { user } = renderLogin();

        await user.type(screen.getByLabelText('Email'), 'not-an-email');
        await user.click(screen.getByLabelText('Password'));   // blur email
        await user.tab();                                         // blur password

        expect(await screen.findByText('Must be valid email')).toBeInTheDocument();
        expect(await screen.findByText('Password is required')).toBeInTheDocument();
    });

    it('logs in and navigates to /dashboard', async () => {
        const { user, router } = renderLogin();

        await user.type(screen.getByLabelText('Email'), 'jamila@amigoscode.com');
        await user.type(screen.getByLabelText('Password'), 'password');
        await user.click(screen.getByRole('button', { name: 'Login' }));

        expect(await screen.findByRole('heading', { name: 'Dashboard' })).toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/dashboard');
        expect(localStorage.getItem('access_token')).not.toBeNull();
    });

    it('shows an error toast and stays on the page when the API rejects', async () => {
        server.use(
            http.post(`${API}/api/v1/auth/login`, () =>
                HttpResponse.json({ message: 'Bad credentials' }, { status: 401 })
            )
        );
        const { user, router } = renderLogin();

        await user.type(screen.getByLabelText('Email'), 'jamila@amigoscode.com');
        await user.type(screen.getByLabelText('Password'), 'wrong');
        await user.click(screen.getByRole('button', { name: 'Login' }));

        expect(await screen.findByText('Bad credentials')).toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/');
    });
});
