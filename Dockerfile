FROM sbtscala/scala-sbt:eclipse-temurin-21_1.10.6_3.6.3 AS builder
WORKDIR /app
COPY build.sbt .
COPY project/ project/
RUN sbt update
COPY src/ src/
RUN sbt assembly

FROM eclipse-temurin:21-jre
RUN groupadd -r appgroup && useradd -r -g appgroup -d /app appuser
WORKDIR /app
COPY --from=builder /app/target/scala-3.6.3/agent-loom-assembly-1.0.0.jar app.jar
RUN chown -R appuser:appgroup /app
USER appuser
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD curl -f http://localhost:8080/health || exit 1
CMD ["java", "-jar", "app.jar"]
