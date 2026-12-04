# syntax=docker/dockerfile:1.7

FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY docs/openapi/openapi.yaml ./docs/openapi/openapi.yaml
COPY src ./src
RUN mvn package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine AS runtime

LABEL org.opencontainers.image.title="UnitMesh Payment Service" \
      org.opencontainers.image.description="Virtual banking accounts, currencies, immutable double-entry ledger, minting, transfers, and conversions" \
      org.opencontainers.image.version="1.0.0" \
      org.opencontainers.image.vendor="UnitMesh" \
      org.opencontainers.image.source="https://github.com/unitmesh/unitmesh-payment-service"

RUN apk add --no-cache curl \
    && addgroup -S unitmesh \
    && adduser -S -G unitmesh unitmesh

WORKDIR /app
COPY --from=builder /build/target/unitmesh-payment-service-*.jar /app/app.jar
RUN chown -R unitmesh:unitmesh /app

USER unitmesh:unitmesh

EXPOSE 8082

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Duser.timezone=UTC"

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8082/actuator/health/readiness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
