# ============================================================
# Multi-stage Dockerfile for reservation-service
# Stage 1: Build with Maven
# Stage 2: Minimal JRE runtime image
# ============================================================

# ── Stage 1: Build ────────────────────────────────────────────────────────── #
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /build

# Copy dependency manifests first to leverage Docker layer cache —
# dependencies are only re-downloaded when pom.xml changes.
COPY mvnw pom.xml ./
COPY .mvn .mvn

# Download dependencies (offline-friendly layer)
RUN ./mvnw dependency:go-offline -B -q

# Copy source and build (skip tests — tests run without live infra)
COPY src src
RUN ./mvnw package -B -q -DskipTests

# ── Stage 2: Runtime ──────────────────────────────────────────────────────── #
FROM eclipse-temurin:21-jre-alpine AS runtime

# Non-root user for security
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
USER appuser

WORKDIR /app

# Copy only the fat JAR from the build stage
COPY --from=builder /build/target/reservation-service-*.jar app.jar

# JVM tuning: container-aware heap sizing
ENV JAVA_OPTS="-XX:+UseContainerSupport \
               -XX:MaxRAMPercentage=75.0 \
               -XX:+UseG1GC \
               -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
