import { setupServer } from 'msw/node';
import { handlers } from './handlers.js';

// One Node "server" (really: a request interceptor) for the whole test run.
export const server = setupServer(...handlers);
