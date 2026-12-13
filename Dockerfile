# 1. The website: a static export that calls the API at /api on the same server.
FROM node:20-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
ENV NEXT_PUBLIC_API_BASE=/api/v1
RUN npm test && npm run build

# 2. The API, with the website bundled in as static files.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
COPY --from=web /web/out ./src/main/resources/static
RUN mvn -B -DskipTests clean package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/erp-backend-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
# Size the heap from the container's memory instead of the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
