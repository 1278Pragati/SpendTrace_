# Stage 1: Build Angular Frontend
FROM node:22-alpine AS frontend-builder
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npx ng build

# Stage 2: Build Spring Boot Backend + Bundle Frontend Static Assets
FROM maven:3.9.9-eclipse-temurin-21 AS backend-builder
WORKDIR /app
COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
RUN ./mvnw dependency:go-offline -q || true
COPY src src
COPY --from=frontend-builder /app/frontend/dist/frontend/browser/ src/main/resources/static/
RUN ./mvnw package -DskipTests

# Stage 3: Lightweight Production Runtime with Tesseract OCR
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=backend-builder /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
