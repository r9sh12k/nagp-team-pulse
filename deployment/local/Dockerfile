# syntax=docker/dockerfile:1
# Local images of every backend service, built from source — only Docker is needed on the machine.
# One build stage compiles the whole Maven reactor once; each target copies its own jar from it, so
# `docker compose build` builds the code a single time for all eight images.
#
# (AWS images are built by CI from each service's own Dockerfile, with layered jars and a scan.)

ARG BUILD_IMAGE=maven:3.9-eclipse-temurin-25
ARG JAVA_IMAGE=eclipse-temurin:25-jre

FROM ${BUILD_IMAGE} AS build
WORKDIR /src
COPY pom.xml ./
COPY platform platform
COPY services services
COPY deployment/local/event-router deployment/local/event-router
# The Maven cache survives rebuilds; tests run in CI (and with ./mvnw verify), not on every image build.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM ${JAVA_IMAGE} AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system app && useradd --system --gid app --uid 10001 app
WORKDIR /app
USER 10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime AS identity
COPY --from=build /src/services/identity/target/identity-service.jar app.jar

FROM runtime AS habit
COPY --from=build /src/services/habit/target/habit-service.jar app.jar

FROM runtime AS event-tracking
COPY --from=build /src/services/event-tracking/service/target/event-tracking-service.jar app.jar

FROM runtime AS challenge
COPY --from=build /src/services/challenge/service/target/challenge-service.jar app.jar

FROM runtime AS insight
COPY --from=build /src/services/insight/service/target/insight-service.jar app.jar

FROM runtime AS notification
COPY --from=build /src/services/notification/target/notification-service.jar app.jar

FROM runtime AS web-bff
COPY --from=build /src/services/web-bff/target/web-bff.jar app.jar

# EventBridge stand-in: routes events to the SQS queues of routing.yaml and runs the four Lambdas in-process
FROM runtime AS event-router
COPY --from=build /src/deployment/local/event-router/target/lib/ lib/
COPY --from=build /src/deployment/local/event-router/target/local-event-router-*.jar lib/
ENTRYPOINT ["java", "-cp", "/app/lib/*", "com.teampulse.tools.router.LocalEventRouter"]
