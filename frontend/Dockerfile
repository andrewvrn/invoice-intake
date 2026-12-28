# Build context: the repository root, because the API client is generated from the contract.
FROM gradle:9.9.4-jdk25 AS client
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/libs.versions.toml gradle/
COPY contract contract
COPY backend backend
RUN --mount=type=cache,id=gradle,target=/home/gradle/.gradle,sharing=locked gradle :contract:generateWebClient --no-daemon --console=plain

FROM node:24.24.0-alpine AS build
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY frontend ./
COPY --from=client /src/frontend/src/api/generated src/api/generated
RUN npm test && npm run build

# Runs as a normal user and listens on 8080.
FROM nginxinc/nginx-unprivileged:1.31.7-alpine
COPY deploy/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
