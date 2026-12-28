FROM node:24-alpine
ARG api_base_url
ARG notification_api_base_url=http://localhost:8081
ARG assistant_api_base_url=http://localhost:8082
WORKDIR /app
COPY package*.json .
RUN npm ci --silent
COPY . .
RUN printf "VITE_API_BASE_URL=%s\nVITE_NOTIFICATION_API_BASE_URL=%s\nVITE_ASSISTANT_API_BASE_URL=%s\n" "${api_base_url}" "${notification_api_base_url}" "${assistant_api_base_url}" > .env
EXPOSE 5173
CMD ["npm", "run", "dev"]
