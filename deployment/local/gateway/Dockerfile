# syntax=docker/dockerfile:1
# The local front door, playing CloudFront's part: serves the built SvelteKit app and routes /bff + /api to
# web-bff and /auth to identity-service on one origin (http://localhost:5173), with the same security headers.

FROM node:22-alpine AS build
WORKDIR /web
COPY web/package.json web/package-lock.json web/.npmrc ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY web/ ./
RUN npm run build

FROM nginx:1.27-alpine
COPY deployment/local/gateway/nginx.conf /etc/nginx/conf.d/default.conf
COPY deployment/local/gateway/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /web/build /usr/share/nginx/html
EXPOSE 5173
