# syntax=docker/dockerfile:1.6
# Compila con las versiones del proyecto (Java 21 / Maven) aunque el Java instalado en Windows sea otro.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline || true
COPY src ./src
# Las pruebas unitarias y de arquitectura (ArchUnit) se ejecutan en cada construcción.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S higiepro && adduser -S higiepro -G higiepro
WORKDIR /app
COPY --from=build /src/target/higiepro-backend.jar /app/app.jar
USER higiepro
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
