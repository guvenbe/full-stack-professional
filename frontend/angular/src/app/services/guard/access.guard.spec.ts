import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { accessGuard, isTokenExpired } from './access.guard';
import { fakeJwt, jwtExpiringIn, storeUser } from '../../../testing/test-helpers';

describe('accessGuard', () => {
  // Functional guards must run inside an injection context.
  const runGuard = () =>
    TestBed.runInInjectionContext(() =>
      accessGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot)
    );

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  it('allows navigation with a non-expired token', () => {
    storeUser(jwtExpiringIn(60 * 60));
    expect(runGuard()).toBe(true);
  });

  it('redirects to /login when the token is expired', () => {
    storeUser(jwtExpiringIn(-60));

    const result = runGuard();

    expect(result).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/login');
  });

  it('redirects to /login when nobody is logged in', () => {
    const result = runGuard() as UrlTree;
    expect(TestBed.inject(Router).serializeUrl(result)).toBe('/login');
  });

  it('redirects to /login when the token is garbage', () => {
    storeUser('not-a-jwt');
    expect(runGuard()).toBeInstanceOf(UrlTree);
  });
});

describe('isTokenExpired', () => {
  const now = Date.UTC(2026, 0, 1);

  it('is false before exp and true at/after exp', () => {
    const token = fakeJwt({ exp: now / 1000 + 10 });
    expect(isTokenExpired(token, now)).toBe(false);
    expect(isTokenExpired(token, now + 10_000)).toBe(true);
  });

  it('treats a token without exp as non-expiring (same as @auth0/angular-jwt)', () => {
    expect(isTokenExpired(fakeJwt({ sub: 'x' }), now)).toBe(false);
  });
});
