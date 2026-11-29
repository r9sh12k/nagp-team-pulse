# syntax=docker/dockerfile:1
# The local front door, playing CloudFront's part: serves the built SvelteKit app and routes /bff + /api to
# web-bff and /auth to identity-service on one origin (http://localhost:5173), with the same security headers.
# Also serves Swagger UI for the API at /swagger/ (local only; the specs are in docs/api/openapi).

FROM node:22-alpine AS build
WORKDIR /web
COPY web/package.json web/package-lock.json web/.npmrc ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY web/ ./
RUN npm run build

FROM node:22-alpine AS swagger
ARG SWAGGER_UI_VERSION=5.36.0
RUN --mount=type=cache,target=/root/.npm npm install --prefix /s --no-audit --no-fund swagger-ui-dist@${SWAGGER_UI_VERSION} \
 && mkdir /out && cd /s/node_modules/swagger-ui-dist \
 && cp index.html index.css swagger-ui.css swagger-ui-bundle.js swagger-ui-standalone-preset.js favicon-32x32.png /out/

FROM nginx:1.27-alpine
COPY deployment/local/gateway/nginx.conf /etc/nginx/conf.d/default.conf
COPY deployment/local/gateway/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /web/build /usr/share/nginx/html
COPY --from=swagger /out/ /usr/share/nginx/html/swagger/
COPY deployment/local/gateway/swagger/swagger-initializer.js /usr/share/nginx/html/swagger/
COPY docs/api/openapi/ /usr/share/nginx/html/swagger/specs/
EXPOSE 5173
