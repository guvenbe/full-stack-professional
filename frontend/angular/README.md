# Angular frontend

Angular 22 (standalone, zoneless, signals) + PrimeNG 22 (Aura theme) + primeflex.

**Requires Node `^22.22.3 || ^24.15.0 || >=26`** (see `.nvmrc`; `nvm use`).

| Command | What it does |
| --- | --- |
| `npm start` | Dev server on http://localhost:4200 (backend expected on :8080, notification service on :8081) |
| `npm run build` | Production build (`@angular/build:application`, esbuild) into `dist/angular` |
| `npm test` | Unit tests once, headless (Vitest + jsdom via `@angular/build:unit-test`) |
| `npm run test:watch` | Unit tests in watch mode |
| `npm run e2e:install` | One-time: download Playwright Chromium |
| `npm run e2e` | Playwright e2e tests; starts `ng serve` and mocks the APIs with `page.route()` |

E2E against a running full stack:

```bash
E2E_BASE_URL=http://localhost:4200 E2E_REAL_BACKEND=true \
E2E_USERNAME=jane@amigoscode.com E2E_PASSWORD=password npm run e2e
```

API URLs live in `src/environments/*.ts` (`api.baseUrl`, `notificationApiUrl`).

PrimeNG 22 is distributed under the PrimeUI license (free Community License for individuals,
students and small organisations). Without a key a small "Invalid PrimeUI License" badge is shown;
put your key in `environment.primeNgLicenseKey`. See https://primeui.dev/licenses.
