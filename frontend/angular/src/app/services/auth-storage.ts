import { AuthenticationResponse } from '../models/authentication-response';

/** localStorage key the whole AuthenticationResponse ({ token, customerDTO }) is stored under. */
export const USER_STORAGE_KEY = 'user';

export function storeAuthenticatedUser(response: AuthenticationResponse): void {
  localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(response));
}

export function getStoredUser(): AuthenticationResponse | null {
  const stored = localStorage.getItem(USER_STORAGE_KEY);
  if (!stored) {
    return null;
  }
  try {
    return JSON.parse(stored) as AuthenticationResponse;
  } catch {
    return null;
  }
}

export function getStoredToken(): string | undefined {
  return getStoredUser()?.token;
}
