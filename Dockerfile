# syntax=docker/dockerfile:1

# Two images come out of this file:
#   tool          the service (default target), what docker-compose.yml runs twice
#   image-build   the CLI a handler repository's CI job runs to build and push a replay image

FROM eclipse-temurin:21-jdk-noble AS jars
WORKDIR /build

# The build files alone decide the build tool and the libraries. `stage` without sources compiles the build's own code
# and downloads the libraries the images copy, none that only tests use. The Scala compiler comes with the sources, in
# the next step. This layer stays when only sources change, and the cache mount keeps the downloads of both steps when a
# build file changes. The wrapper checks the Gradle it downloads against the checksum in gradle/wrapper.
# The mount is locked: Gradle cannot share its caches with a Gradle in another container.
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/ gradle/
COPY build-logic/ build-logic/
COPY --parents */build.gradle.kts tool/src/test/coverage-fixture/build.gradle.kts ./
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon stage

COPY adapter-api/ adapter-api/
COPY domain/ domain/
COPY protocol/ protocol/
COPY recording/ recording/
COPY registry-auth/ registry-auth/
COPY image-adapters/ image-adapters/
COPY engine/ engine/
COPY image-build/ image-build/
COPY tool/ tool/
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon stage


FROM node:22-slim AS pages
WORKDIR /build/web
COPY web/package.json web/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY web/ ./
RUN npm run build


FROM eclipse-temurin:21-jre-noble AS image-build
COPY --from=jars /build/build/stage/image-build/ /opt/replay/image-build/
# A CI job mounts its checkout here: source roots are named relative to the working directory.
WORKDIR /work
# It reads the checkout and writes only to the temporary folder. `docker run --user` may name the checkout's owner.
USER 10001:10001
ENTRYPOINT ["java", "-cp", "/opt/replay/image-build/*", "replay.imagebuild.Main"]


FROM eclipse-temurin:21-jre-noble AS tool
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin replay \
 && install -d -o replay -g replay /var/cache/replay/images
COPY --from=jars /build/build/stage/tool/ /opt/replay/tool/
COPY --from=jars /build/build/stage/engine/ /opt/replay/engine/
COPY --from=jars /build/build/stage/jacocoagent.jar /opt/replay/jacocoagent.jar
COPY --from=pages /build/web/dist/ /opt/replay/web/
USER replay
EXPOSE 8080
# The commit the image is built from, which the tool logs when it starts: --build-arg BUILD_COMMIT=$(git rev-parse HEAD)
ARG BUILD_COMMIT=unknown
ENV BUILD_COMMIT=${BUILD_COMMIT}
LABEL org.opencontainers.image.revision=${BUILD_COMMIT}
# The heap of the tool's own JVM, a setting like any other (docs/settings.md). The replay JVM has REPLAY_JVM_HEAP.
ENV TOOL_JVM_HEAP=512m
# A shell starts the JVM, for two things the JVM cannot do for itself: forbid core files, to itself and to the replay
# JVM it starts, and take its heap from the environment. `exec` then puts the JVM in the shell's place, so it is
# process 1 and SIGTERM reaches it: the instance then releases the hours it holds.
# The core limit and the -XX flags keep recorded values off the disk (docs/architecture.md, section 14).
ENTRYPOINT ["sh", "-c", "ulimit -c 0 && exec java \
  -Xmx\"$TOOL_JVM_HEAP\" \
  -XX:-HeapDumpOnOutOfMemoryError \
  -XX:+ExitOnOutOfMemoryError \
  -XX:+DisableAttachMechanism \
  -XX:-CreateCoredumpOnCrash \
  -XX:ErrorFile=/dev/null \
  -XX:-UsePerfData \
  -cp '/opt/replay/tool/*' \
  replay.tool.Main"]
