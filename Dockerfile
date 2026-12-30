# The relay (relay/) with the web app (web/) built in. It lives at the repository root because the web
# app shares the app's Kotlin (android/core/domain):
#   docker build -t geenregen-relay .
# relay/docker-compose.yaml does this for you with `docker compose up -d --build`.
# relay/Dockerfile builds the relay alone, without the web app.

# The web page: the shared Kotlin compiled to JavaScript (Gradle, which needs a JDK), then Vite.
# Its output is the same on every platform, so it is built once, on the build machine's own platform.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS jdk
FROM --platform=$BUILDPLATFORM node:26-bookworm-slim AS web
COPY --from=jdk /opt/java/openjdk /opt/java/openjdk
ENV JAVA_HOME=/opt/java/openjdk PATH=/opt/java/openjdk/bin:$PATH COREPACK_ENABLE_DOWNLOAD_PROMPT=0
# Node 25 and newer no longer ship corepack, so it comes from npm; corepack then provides the pnpm
# version that web/package.json names.
RUN npm install -g corepack && corepack enable pnpm
WORKDIR /src
# What changes least comes first, so a change to the page doesn't redo the Kotlin build.
COPY web/package.json web/pnpm-lock.yaml web/
RUN cd web && pnpm install --frozen-lockfile
COPY android/gradlew android/gradle.properties android/settings.gradle.kts android/build.gradle.kts android/
COPY android/gradle android/gradle
COPY android/kotlin-js-store android/kotlin-js-store
COPY android/core/domain android/core/domain
COPY web/bridge web/bridge
RUN --mount=type=cache,id=geenregen-gradle,target=/root/.gradle \
    cd android && ./gradlew -PwebOnly=true --no-daemon --console=plain :web-bridge:jsNodeProductionLibraryDistribution
COPY web/index.html web/tsconfig.json web/vite.config.ts web/
COPY web/public web/public
COPY web/src web/src
RUN cd web && pnpm build

FROM python:3.14-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /app
COPY relay/requirements.txt .
RUN pip install -r requirements.txt

COPY relay/geenregen_relay ./geenregen_relay
# The web page, served at / once WEB_PASSWORD is set (geenregen_relay/web.py).
COPY --from=web /src/web/dist ./web
# Make the code readable for the non-root user, whatever the file modes in the checkout are.
RUN chmod -R a+rX /app

RUN useradd --system --uid 10001 relay
USER relay

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8080/healthz', timeout=4)"

# X-Forwarded-For counts only when it comes from the reverse proxy; see relay/Dockerfile. Never "*".
CMD ["uvicorn", "geenregen_relay.main:app", "--host", "0.0.0.0", "--port", "8080", "--proxy-headers", "--forwarded-allow-ips", "172.16.0.0/12,192.168.0.0/16"]
