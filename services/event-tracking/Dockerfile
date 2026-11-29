# syntax=docker/dockerfile:1
# Runtime image of event-tracking-service (Backend.md §10.4, ADR-026). CI builds the Boot jar first (`./mvnw verify`,
# platform artifacts come from GitHub Packages) and passes it in; the image never contains build tools,
# configuration or secrets.
#
#   docker build --build-arg JAR_FILE=service/target/event-tracking-service.jar -t event-tracking-service:<git-sha> .

ARG JAVA_IMAGE=eclipse-temurin:25-jre

FROM ${JAVA_IMAGE} AS extract
WORKDIR /x
ARG JAR_FILE
COPY ${JAR_FILE} app.jar
# Layered extraction: dependencies change rarely and are cached separately from application code.
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination out

FROM ${JAVA_IMAGE}
# curl is only used by the ECS container health check on the management port.
RUN apt-get update && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system app && useradd --system --gid app --uid 10001 app
WORKDIR /app
COPY --from=extract /x/out/dependencies/ ./
COPY --from=extract /x/out/spring-boot-loader/ ./
COPY --from=extract /x/out/snapshot-dependencies/ ./
COPY --from=extract /x/out/application/ ./
USER 10001
EXPOSE 8080 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
