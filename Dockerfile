# Builds the two demo images from the sources. Pick one with --target:
#   docker build --target worker .
#   docker build --target frontend .
# compose.yaml builds both: `make app-up` builds and starts the whole demo.

# ---------------------------------------------------------------------------
# Build: compile both apps in one Maven reactor run, then split each fat jar
# into the layers Spring Boot defines (dependencies change less often than
# the application code, so they get their own image layers).
# ---------------------------------------------------------------------------
# Ubuntu-based JDK, not Alpine: musl's resolver fails on some hosts (Podman
# machine's DNS) to resolve repo.maven.apache.org, which glibc resolves fine.
# The image has neither curl nor wget: the Maven Wrapper then downloads Maven
# with Java itself.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /build

# Poms first: dependencies resolve before the sources arrive, so a source-only
# change skips this step.
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY booking-api/pom.xml booking-api/
COPY booking-worker/pom.xml booking-worker/
COPY booking-frontend/pom.xml booking-frontend/
# The cache mount keeps Maven's local repository (and the Maven distribution
# the wrapper downloads) between builds. Buildah needs an explicit id to
# reuse it. Compose builds both targets at once, each running this stage:
# `locked` makes them take turns, since two wrappers installing Maven into the
# same empty cache break each other.
RUN --mount=type=cache,id=temporal-statemachine-demo-m2,target=/root/.m2,sharing=locked \
    ./mvnw -B -q dependency:go-offline

COPY booking-api/src booking-api/src
COPY booking-worker/src booking-worker/src
COPY booking-frontend/src booking-frontend/src
RUN --mount=type=cache,id=temporal-statemachine-demo-m2,target=/root/.m2,sharing=locked \
    ./mvnw -B -q -DskipTests package

# `extract` names the launcher jar after its source: copy each fat jar to
# application.jar first, so both images start the same way.
RUN set -e; \
    for app in booking-worker booking-frontend; do \
      cp "$app"/target/"$app"-*.jar "$app/application.jar"; \
      java -Djarmode=tools -jar "$app/application.jar" extract --layers --destination "extracted/$app"; \
    done

# ---------------------------------------------------------------------------
# Runtime base shared by both apps: JRE only, non-root user.
# ---------------------------------------------------------------------------
FROM eclipse-temurin:25-jre-alpine AS runtime
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
# -XX:AOTCache loads the class cache produced by the training run below.
# MaxRAMPercentage sizes the heap from the container memory limit, and
# ExitOnOutOfMemoryError lets Compose restart a JVM that ran out of memory
# instead of leaving it half-alive.
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", \
            "-jar", "application.jar"]

# ---------------------------------------------------------------------------
# Worker image: the Temporal Worker hosting the booking workflow and its
# feedback child workflow.
# ---------------------------------------------------------------------------
FROM runtime AS worker
# One COPY per layer, least to most frequently changing.
COPY --from=build --chown=app:app /build/extracted/booking-worker/dependencies/ ./
COPY --from=build --chown=app:app /build/extracted/booking-worker/spring-boot-loader/ ./
COPY --from=build --chown=app:app /build/extracted/booking-worker/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /build/extracted/booking-worker/application/ ./
# Training run: start the app until its context is refreshed, then exit, and
# record the loaded classes in app.aot. It runs in this stage, on the very jar
# files the container starts, because the JVM ignores a cache built against
# a different classpath. No Temporal server is needed: the client connects
# lazily, and the starter only starts polling on ApplicationReadyEvent, which
# comes after the refresh this run stops at.
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar application.jar
USER app:app

# ---------------------------------------------------------------------------
# Frontend image: the web UI, a Temporal client only.
# ---------------------------------------------------------------------------
FROM runtime AS frontend
COPY --from=build --chown=app:app /build/extracted/booking-frontend/dependencies/ ./
COPY --from=build --chown=app:app /build/extracted/booking-frontend/spring-boot-loader/ ./
COPY --from=build --chown=app:app /build/extracted/booking-frontend/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /build/extracted/booking-frontend/application/ ./
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar application.jar
USER app:app
EXPOSE 8080
