# Backend-only image for Cloud Run (PLAN.md sec 3.2). The site is on Cloudflare Pages and the
# gateway is a Worker, so neither is in here (.dockerignore excludes gateway/).
# Base images are pinned by digest; Dependabot (docker ecosystem) proposes updates.
# Keep both stages on Java 25 (LTS, CLAUDE.md): reject Dependabot bumps of the temurin suffix.

FROM maven:3.10.0-eclipse-temurin-25@sha256:84bd96155bf37d1be2858433aee89320f487c2d21faf06406640e7dc2b82d686 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
# Tests and the format check run in CI (mvn -B verify) before this build.
RUN mvn -B -q -DskipTests package && cp target/craftedbyk-api-*.jar /build/app.jar

FROM eclipse-temurin:25-jre@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c
RUN useradd --system --uid 1001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build /build/app.jar /app/app.jar
USER 1001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
