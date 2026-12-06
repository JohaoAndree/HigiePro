# syntax=docker/dockerfile:1.6
# higiepro-proxy: Nginx 1.25 (terminación TLS, balanceo, rate limiting) + bundles de las dos SPA.
FROM node:22-alpine AS backoffice
WORKDIR /app
COPY frontend-backoffice/package.json frontend-backoffice/package-lock.json* ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend-backoffice/ ./
ARG VITE_DEMO_HABILITADA=false
ENV VITE_DEMO_HABILITADA=$VITE_DEMO_HABILITADA
RUN npm run build

FROM node:22-alpine AS tienda
WORKDIR /app
COPY frontend-storefront/package.json frontend-storefront/package-lock.json* ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend-storefront/ ./
RUN npm run build

FROM nginx:1.25-alpine
RUN apk add --no-cache openssl
COPY infra/proxy/nginx.conf /etc/nginx/nginx.conf
COPY infra/proxy/templates/ /etc/nginx/templates/
COPY infra/proxy/higiepro/ /etc/nginx/higiepro/
COPY infra/proxy/05-certificados.sh /docker-entrypoint.d/05-certificados.sh
RUN chmod +x /docker-entrypoint.d/05-certificados.sh && rm -f /etc/nginx/conf.d/default.conf
COPY --from=backoffice /app/dist /usr/share/nginx/html/backoffice
COPY --from=tienda /app/dist /usr/share/nginx/html/tienda
EXPOSE 80 443 8443
