# Build stage. Copy file Gradle trước để cache layer dependencies, chỉ đổi khi build.gradle đổi.
FROM gradle:jdk21-corretto AS build
WORKDIR /app
# Đặt cache trong layer build để CI dùng lại được trên runner mới.
ENV GRADLE_USER_HOME=/app/.gradle-user-home

COPY build.gradle settings.gradle gradlew ./
COPY gradle ./gradle
RUN chmod +x gradlew
RUN for delay in 0 30 90; do \
      sleep "$delay"; \
      if ./gradlew resolveBootJarDependencies --no-daemon --max-workers=2; then exit 0; fi; \
    done; exit 1

COPY src ./src
RUN ./gradlew bootJar --offline --no-daemon

# Run stage: chỉ JRE, user không phải root.
FROM eclipse-temurin:22-jre-jammy
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN useradd -r -u 1000 -g root appuser

COPY --from=build --chown=appuser:root /app/build/libs/*SNAPSHOT.jar app.jar

USER appuser

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/health || exit 1

# MaxRAMPercentage=70: heap theo mem_limit của container (mặc định JVM chỉ lấy 25%).
ENTRYPOINT ["java", \
    "-XX:+UseContainerSupport", \
    "-XX:MaxRAMPercentage=70", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-XX:+UseG1GC", \
    "-jar", "app.jar"]
