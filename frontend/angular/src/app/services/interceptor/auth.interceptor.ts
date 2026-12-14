import { HttpInterceptorFn } from '@angular/common/http';
import { getStoredToken } from '../auth-storage';

/**
 * Functional interceptor: attaches `Authorization: Bearer <token>` to every outgoing
 * request (customer API on :8080 and notification API on :8081) when a token is stored.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const token = getStoredToken();
  if (!token) {
    return next(req);
  }
  return next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }));
};
