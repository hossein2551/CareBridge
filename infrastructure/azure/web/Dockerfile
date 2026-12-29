FROM node:24-alpine AS build

WORKDIR /app

COPY carebridge-web/package.json carebridge-web/package-lock.json ./

RUN npm ci

COPY carebridge-web/ .

ARG VITE_KEYCLOAK_URL
ARG VITE_API_URL=

ENV VITE_KEYCLOAK_URL=$VITE_KEYCLOAK_URL
ENV VITE_API_URL=$VITE_API_URL

RUN test -n "$VITE_KEYCLOAK_URL" && npm run build

FROM nginx:stable-alpine

RUN apk upgrade --no-cache \
    && apk add --no-cache ca-certificates gettext \
    && update-ca-certificates

COPY --from=build /app/dist /usr/share/nginx/html

COPY infrastructure/azure/web/default.conf.template /opt/carebridge/default.conf.template

COPY infrastructure/azure/web/15-configure-gateway.sh /docker-entrypoint.d/15-configure-gateway.sh

RUN sed -i 's/\r$//' /docker-entrypoint.d/15-configure-gateway.sh \
    && chmod 755 /docker-entrypoint.d/15-configure-gateway.sh

COPY carebridge-web/nginx-main.conf /etc/nginx/nginx.conf

RUN chown 101:101 /etc/nginx/conf.d /etc/nginx/conf.d/default.conf

USER 101:101

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=5s --retries=5 CMD wget -q -O /dev/null http://127.0.0.1:8080/gateway/health || exit 1
