# Stage 1: Build the JAR using Java 25 & Maven inside Docker (for standalone docker builds)
FROM maven:3.9.16-eclipse-temurin-25 AS builder
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B clean package -DskipTests

# Stage 2: Fast CI runtime container reusing the JAR built in the Maven workflow step
FROM eclipse-temurin:25-jre AS ci-runtime
WORKDIR /app
COPY target/*.jar app.jar
EXPOSE 9091
ENTRYPOINT ["java", "-jar", "app.jar"]

# Stage 3 (default): Minimal Java 25 runtime container for standalone docker builds
FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app
COPY --from=builder /app/target/*.jar app.jar
EXPOSE 9091
ENTRYPOINT ["java", "-jar", "app.jar"]