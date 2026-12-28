import { AuthenticationResponse } from '../app/models/authentication-response';
import { USER_STORAGE_KEY } from '../app/services/auth-storage';

/** Builds an (unsigned) JWT whose payload contains the given claims. Good enough for jwt-decode. */
export function fakeJwt(claims: Record<string, unknown>): string {
  const encode = (obj: unknown) =>
    btoa(JSON.stringify(obj)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(claims)}.signature`;
}

/** A JWT that expires `secondsFromNow` seconds from now (negative = already expired). */
export function jwtExpiringIn(secondsFromNow: number): string {
  return fakeJwt({ sub: 'jane@amigoscode.com', exp: Math.floor(Date.now() / 1000) + secondsFromNow });
}

/** Stores an AuthenticationResponse the same way LoginComponent does. */
export function storeUser(token: string, overrides: Partial<AuthenticationResponse> = {}): void {
  const response: AuthenticationResponse = {
    token,
    customerDTO: { id: 1, name: 'Jane', username: 'jane@amigoscode.com', roles: ['ROLE_USER'] },
    ...overrides
  };
  localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(response));
}
