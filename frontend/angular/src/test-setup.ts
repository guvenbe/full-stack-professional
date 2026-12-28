// Global test setup, runs before every spec file (see angular.json -> test.options.setupFiles).
// Angular's unit-test builder already initialises the TestBed environment (zoneless, jsdom).
import { afterEach } from 'vitest';

afterEach(() => {
  localStorage.clear();
});
