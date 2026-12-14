// k6 load test for amigoscode-api (Chapter 16).
//
// Normal traffic (default scenario "journey"):
//   docker run --rm -i --network fsp-obs_backend -e BASE_URL=http://amigoscode-api:8080 \
//     grafana/k6:latest run - < observability/k6/load-test.js
//   # or with k6 installed locally:  k6 run -e BASE_URL=http://localhost:8088 observability/k6/load-test.js
//
// Break things on purpose (fires the HighErrorRate alert): add  -e SCENARIO=errors
//
// Every virtual user (VU): register -> log in -> list -> get -> update. Thresholds turn the run
// red if p95 latency >= 500ms or more than 1% of requests fail: a tiny SLO in code.
import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8088';
const SCENARIO = __ENV.SCENARIO || 'journey';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

const registrations = new Counter('registrations');

const scenarios = {
  journey: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '30s', target: 10 },  // warm up
      { duration: '1m', target: 10 },   // steady
      { duration: '15s', target: 0 },   // cool down
    ],
    exec: 'journey',
  },
  errors: {
    // ~20 requests/s, about half of them 5xx -> 5xx ratio far above the 5% alert threshold
    executor: 'constant-arrival-rate',
    rate: 20,
    timeUnit: '1s',
    duration: '4m',
    preAllocatedVUs: 10,
    exec: 'errors',
  },
};

export const options = {
  scenarios: { [SCENARIO]: scenarios[SCENARIO] },
  thresholds:
    SCENARIO === 'journey'
      ? {
          http_req_duration: ['p(95)<500'], // latency SLO
          http_req_failed: ['rate<0.01'],   // error-rate SLO
          checks: ['rate>0.99'],
        }
      : {}, // the error scenario is SUPPOSED to fail
};

export function journey() {
  // unique email per iteration: registration must not collide
  const email = `k6-${__VU}-${__ITER}-${Date.now()}@amigoscode.com`;
  const password = 'password';
  let token;
  let id;

  group('register', () => {
    const res = http.post(
      `${BASE_URL}/api/v1/customers`,
      JSON.stringify({ name: `K6 User ${__VU}`, email, password, age: 20 + (__ITER % 50), gender: 'MALE' }),
      { headers: JSON_HEADERS, tags: { name: 'POST /api/v1/customers' } },
    );
    check(res, { 'registered (200)': (r) => r.status === 200 });
    registrations.add(1);
  });

  group('login', () => {
    const res = http.post(`${BASE_URL}/api/v1/auth/login`, JSON.stringify({ username: email, password }), {
      headers: JSON_HEADERS,
      tags: { name: 'POST /api/v1/auth/login' },
    });
    check(res, { 'logged in (200)': (r) => r.status === 200 });
    token = res.headers['Authorization']; // the backend returns the raw JWT in this header
    id = res.json('customerDTO.id');
  });

  const auth = { headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` } };

  group('list + get', () => {
    const list = http.get(`${BASE_URL}/api/v1/customers`, { ...auth, tags: { name: 'GET /api/v1/customers' } });
    check(list, { 'list (200)': (r) => r.status === 200 });
    const one = http.get(`${BASE_URL}/api/v1/customers/${id}`, { ...auth, tags: { name: 'GET /api/v1/customers/{id}' } });
    check(one, { 'get (200)': (r) => r.status === 200 });
  });

  group('update', () => {
    const res = http.put(`${BASE_URL}/api/v1/customers/${id}`, JSON.stringify({ name: `Renamed ${__ITER}` }), {
      ...auth,
      tags: { name: 'PUT /api/v1/customers/{id}' },
    });
    check(res, { 'updated (200)': (r) => r.status === 200 });
  });

  sleep(1);
}

export function errors() {
  // Half: an unauthenticated read (403, a 4xx: NOT counted by the 5xx alert).
  // Half: malformed JSON. You'd expect 400, but DefaultExceptionHandler's catch-all
  // @ExceptionHandler(Exception.class) turns the parse error into a 500. Observability
  // just found a real bug for us (see the chapter's mission).
  if (Math.random() < 0.5) {
    http.get(`${BASE_URL}/api/v1/customers/999999999`, { tags: { name: 'GET /api/v1/customers/{id}' } });
  } else {
    http.post(`${BASE_URL}/api/v1/customers`, '{"name": broken json', {
      headers: JSON_HEADERS,
      tags: { name: 'POST /api/v1/customers (bad)' },
    });
  }
}
