# ==============================================================================
# Stage 1: Build & Package with Maven (multi-arch: ARM64 & AMD64)
# ==============================================================================
FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build

# Cache Maven dependencies by copying pom.xml first
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Copy source code and build production jar
COPY src ./src
RUN mvn clean package -DskipTests -B

# ==============================================================================
# Stage 2: Production JRE Runtime on Ubuntu 22.04 Jammy (multi-arch: ARM64 & AMD64)
# ==============================================================================
FROM eclipse-temurin:17-jre-jammy AS runner

# Create dedicated unprivileged system group and user (UID/GID 1001)
RUN groupadd --gid 1001 --system appgroup && \
    useradd --uid 1001 --system --gid appgroup --shell /usr/sbin/nologin --no-create-home appuser

WORKDIR /app

# Copy executable jar from builder stage
COPY --from=builder --chown=appuser:appgroup /build/target/backend-0.0.1-SNAPSHOT.jar /app/app.jar

# Container-aware JVM memory settings and secure random source
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

# Expose internal backend port
EXPOSE 8080

# Health check using curl included in eclipse-temurin:17-jre-jammy
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/api/health | grep -q "UP" || exit 1

# Create logs and local persistent upload directories owned by appuser
RUN mkdir -p /app/logs /app/uploads && chown -R appuser:appgroup /app/logs /app/uploads

# Run as non-root user
USER appuser

ENTRYPOINT ["java", "-jar", "app.jar"]
