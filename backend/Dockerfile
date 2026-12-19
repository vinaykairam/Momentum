# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /src
COPY backend/pom.xml .
COPY backend/src ./src
# The Maven cache survives between builds, so only changed dependencies are downloaded.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre

WORKDIR /app
COPY --from=build /src/target/momentum.jar /app/momentum.jar
RUN useradd --system --no-create-home momentum
USER momentum

EXPOSE 8000

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/momentum.jar"]
