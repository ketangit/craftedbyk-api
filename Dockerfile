# Backend-only image for Cloud Run (PLAN.md sec 3.2). The site is on Cloudflare Pages and the
# gateway is a Worker, so neither is in here (.dockerignore excludes gateway/).
# Base images are pinned by digest; Dependabot (docker ecosystem) proposes updates.
# Keep both stages on Java 25 (LTS, CLAUDE.md): reject Dependabot bumps of the temurin suffix.

FROM maven:3.10.0-eclipse-temurin-27@sha256:a83dca2f65c72ace081f55a63231adbd6d88741caa4fdc68f7d5c9e450d1070c AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
# Tests and the format check run in CI (mvn -B verify) before this build.
RUN mvn -B -q -DskipTests package && cp target/craftedbyk-api-*.jar /build/app.jar

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
RUN useradd --system --uid 1001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build /build/app.jar /app/app.jar
USER 1001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
