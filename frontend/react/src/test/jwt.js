// Build an *unsigned* JWT that jwt-decode can read. Good enough for the UI,
// which only decodes the token (the backend is the one that verifies signatures).
const base64Url = (obj) =>
    btoa(JSON.stringify(obj)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');

export const makeJwt = ({
    sub = 'jamila@amigoscode.com',
    scopes = ['ROLE_USER'],
    expiresInSeconds = 60 * 60,
} = {}) => {
    const now = Math.floor(Date.now() / 1000);
    return [
        base64Url({ alg: 'HS256', typ: 'JWT' }),
        base64Url({ sub, scopes, iat: now, exp: now + expiresInSeconds }),
        'test-signature',
    ].join('.');
};

/** Put a valid token in localStorage, i.e. "be logged in" before rendering. */
export const loginAs = (claims) => {
    const token = makeJwt(claims);
    localStorage.setItem('access_token', token);
    return token;
};
