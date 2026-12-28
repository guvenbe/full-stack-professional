# syntax=docker/dockerfile:1
# Angular app as a static site behind unprivileged nginx (uid 101, port 8080).
#
#   docker build -t amigoscode/amigoscode-angular:local frontend/angular
#
# The app is served under /angular/ (in Kubernetes the React app owns /), so
# docker run -p 4200:8080 ... then open http://localhost:4200/angular/ .
# The API URLs are baked into environment.prod.ts at build time; empty = same origin,
# so /api/v1/... goes to whatever host served the page (the Gateway in Kubernetes).
FROM node:24.24.0-alpine AS build
ARG API_BASE_URL=
ARG NOTIFICATION_API_URL=
WORKDIR /app
COPY package*.json ./
RUN npm ci --silent
COPY . .
RUN printf "export const environment = {\n  api: { baseUrl: '%s', authUrl: 'api/v1/auth/login', customerUrl: 'api/v1/customers' },\n  notificationApiUrl: '%s',\n  primeNgLicenseKey: ''\n};\n" \
      "${API_BASE_URL}" "${NOTIFICATION_API_URL}" > src/environments/environment.prod.ts \
    && npx ng build --configuration production --base-href /angular/

FROM nginxinc/nginx-unprivileged:1.31.7-alpine
COPY <<'EOF' /etc/nginx/conf.d/default.conf
server {
    listen 8080;
    root /usr/share/nginx/html;
    location = / {
        return 302 /angular/;
    }
    # client-side routing: unknown paths under the base href get the app's index.html
    location /angular/ {
        try_files $uri $uri/ /angular/index.html;
    }
}
EOF
COPY --from=build /app/dist/angular/browser /usr/share/nginx/html/angular/
EXPOSE 8080
