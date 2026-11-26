FROM node:22-alpine AS ui
WORKDIR /ui
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
COPY --from=ui /ui/dist/supportlens/browser/ ./src/main/resources/static/
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S supportlens && adduser -S supportlens -G supportlens
WORKDIR /app
COPY --from=build /app/target/supportlens-*.jar app.jar
USER supportlens
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
