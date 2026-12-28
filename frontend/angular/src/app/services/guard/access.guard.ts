import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { jwtDecode } from 'jwt-decode';
import { getStoredToken } from '../auth-storage';

/** True when the JWT cannot be decoded or its `exp` claim (seconds since epoch) is in the past. */
export function isTokenExpired(token: string, now: number = Date.now()): boolean {
  try {
    const { exp } = jwtDecode(token);
    // Same semantics as @auth0/angular-jwt: a token without `exp` never expires.
    return exp !== undefined && exp * 1000 <= now;
  } catch {
    return true;
  }
}

/** Functional guard: lets the user in with a valid, non-expired token; otherwise redirects to /login. */
export const accessGuard: CanActivateFn = () => {
  const router = inject(Router);
  const token = getStoredToken();
  if (token && !isTokenExpired(token)) {
    return true;
  }
  return router.createUrlTree(['login']);
};
