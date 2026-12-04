# syntax=docker/dockerfile:1.7-labs
# Builds both deployable images from one Gradle pass:
#   docker build -f deploy/Dockerfile --target server -t axleos-server .
#   docker build -f deploy/Dockerfile --target web    -t axleos-web .
# The second build reuses the cached `gradle` stage, so Gradle only runs once.

# ---- 1. Gradle: Ktor server distribution + sharedLogic JS library ----
FROM eclipse-temurin:21-jdk AS gradle
WORKDIR /src
# Leave the web app out: a web-only change then reuses the cached Gradle step instead of
# recompiling Kotlin (about 5 minutes on the 1-CPU build server).
COPY --exclude=webApp --exclude=Jenkinsfile --exclude=deploy . .
# Low memory settings: the build server has 1 CPU and ~4 GB RAM.
# The Gradle cache lives in a BuildKit cache mount, so dependencies, Node and Yarn
# downloaded by the Kotlin/JS plugin are reused between builds. --build-cache stores task
# outputs there too, so a module whose code didn't change isn't compiled again.
RUN --mount=type=cache,target=/root/.gradle \
    sed -i 's/\r$//' gradlew && chmod +x gradlew && \
    ./gradlew --no-daemon --no-configuration-cache --build-cache --console=plain \
      -Dorg.gradle.jvmargs="-Xmx1536m -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8" \
      -Pkotlin.compiler.execution.strategy=in-process \
      -Dorg.gradle.workers.max=1 \
      :server:installDist :sharedLogic:jsBrowserDevelopmentLibraryDistribution

# ---- 2. Web app (React + Vite) ----
FROM node:22-alpine AS web-build
WORKDIR /src
COPY package.json package-lock.json ./
COPY webApp/package.json webApp/
COPY --from=gradle /src/sharedLogic/build/dist/js/developmentLibrary sharedLogic/build/dist/js/developmentLibrary
RUN npm ci --no-audit --no-fund
COPY webApp webApp
RUN npm run build -w webApp

# ---- 3a. API image ----
FROM eclipse-temurin:21-jre AS server
WORKDIR /app
COPY --from=gradle /src/server/build/install/server /app
RUN useradd --system --uid 10001 --home /app axleos && \
    mkdir -p /app/data/media && chown -R axleos /app/data
USER axleos
ENV MEDIA_DIR=/app/data/media \
    JAVA_OPTS="-Xmx512m -XX:+UseSerialGC"
EXPOSE 8080
CMD ["/app/bin/server"]

# ---- 3b. Web image ----
FROM nginx:1.27-alpine AS web
COPY deploy/web-nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=web-build /src/webApp/dist /usr/share/nginx/html
EXPOSE 80
