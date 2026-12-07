# Backend-only image for Cloud Run (PLAN.md sec 3.2). The site is on Cloudflare Pages and the
# gateway is a Worker, so neither is in here (.dockerignore excludes gateway/).
# Base images are pinned by digest; Dependabot (docker ecosystem) proposes updates.

FROM maven:3.9.12-eclipse-temurin-25@sha256:4f82a03a7d6679281952d628131299b1be88d7030a49c6a2b7d2ba2642e44e3e AS build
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
