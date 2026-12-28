import { describe, expect, it } from 'vitest';
import { renderWithProviders, screen } from '../../test/renderWithProviders.jsx';
import { routes } from '../../routes.jsx';

describe('<Signup> (full app routes)', () => {
    it('registers, stores the token and lands on the dashboard', async () => {
        // render the *real* route table, starting at /signup
        const { user, router } = renderWithProviders(null, { routes, route: '/signup' });

        await user.type(screen.getByLabelText('Name'), 'Jane');
        await user.type(screen.getByLabelText('Email Address'), 'jane@amigoscode.com');
        const age = screen.getByLabelText('Age');
        await user.clear(age);
        await user.type(age, '25');
        await user.type(screen.getByLabelText('Password'), 'secret');
        await user.selectOptions(screen.getByLabelText('Gender'), 'FEMALE');
        await user.click(screen.getByRole('button', { name: 'Submit' }));

        expect(await screen.findByRole('heading', { name: 'Dashboard', level: 1 })).toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/dashboard');
        expect(localStorage.getItem('access_token')).toBeTruthy();
        // the header shows who is logged in (decoded from the JWT)
        expect(screen.getAllByText('jane@amigoscode.com').length).toBeGreaterThan(0);
    });

    it('links back to the login page', async () => {
        const { user, router } = renderWithProviders(null, { routes, route: '/signup' });
        await user.click(screen.getByRole('link', { name: /login now/i }));
        expect(await screen.findByRole('heading', { name: /sign in/i })).toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/');
    });
});
