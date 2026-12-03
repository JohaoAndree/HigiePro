# syntax=docker/dockerfile:1.6
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline || true
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S higiepro && adduser -S higiepro -G higiepro
WORKDIR /app
COPY --from=build /src/target/higiepro-worker.jar /app/app.jar
USER higiepro
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
