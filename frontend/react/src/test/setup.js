// Runs before every test file (see `test.setupFiles` in vite.config.js).
import '@testing-library/jest-dom/vitest';
import { afterAll, afterEach, beforeAll, vi } from 'vitest';
import { cleanup } from '@testing-library/react';
import axios from 'axios';
import { server } from './server.js';

// ---- axios adapter ---------------------------------------------------------
// In jsdom, axios picks the XMLHttpRequest adapter, and jsdom's XHR enforces
// CORS like a real browser. Our MSW mocks don't send CORS headers (the real
// Spring backend does), so every call would fail with "Network Error".
// Tests aren't about CORS -> use Node's fetch (no CORS) which MSW intercepts.
axios.defaults.adapter = 'fetch';

// ---- MSW lifecycle --------------------------------------------------------
// 'error' makes a test fail loudly if the app calls an endpoint we forgot to mock.
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => {
    server.resetHandlers(); // drop per-test overrides
    cleanup();
    localStorage.clear();
    vi.useRealTimers();
});
afterAll(() => server.close());

// ---- Browser APIs jsdom doesn't implement but Chakra v3 / Ark UI use ------
if (!window.matchMedia) {
    window.matchMedia = (query) => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: () => {},
        removeListener: () => {},
        addEventListener: () => {},
        removeEventListener: () => {},
        dispatchEvent: () => false,
    });
}

class NoopObserver {
    observe() {}
    unobserve() {}
    disconnect() {}
    takeRecords() { return []; }
}
window.ResizeObserver ??= NoopObserver;
window.IntersectionObserver ??= NoopObserver;

window.scrollTo = () => {};
Element.prototype.scrollTo ??= () => {};
Element.prototype.scrollIntoView ??= () => {};
Element.prototype.getAnimations ??= () => [];
// Chakra Image / Avatar call URL.createObjectURL in some paths
URL.createObjectURL ??= () => 'blob:mock';
URL.revokeObjectURL ??= () => {};
