# Stage 1: Build Spring Boot backend JAR
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY backend/pom.xml backend/pom.xml
RUN mvn -f backend/pom.xml dependency:go-offline -B
COPY backend/src backend/src
RUN mvn -f backend/pom.xml clean package -DskipTests -B

# Stage 2: Runtime image with Java 21 + Node.js for snarkjs ZK engine
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates gnupg && \
    curl -fsSL https://deb.nodesource.com/setup_22.x | bash - && \
    apt-get install -y --no-install-recommends nodejs && \
    apt-get clean && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=builder /build/backend/target/veriledger-backend-0.1.0-SNAPSHOT.jar /app/app.jar
COPY zk-engine/package.json zk-engine/package-lock.json /app/zk-engine/
RUN cd /app/zk-engine && npm ci --omit=dev
COPY zk-engine/circuits /app/zk-engine/circuits
COPY zk-engine/scripts /app/zk-engine/scripts
COPY zk-engine/build /app/zk-engine/build

RUN groupadd --system solvexa && useradd --system --gid solvexa --create-home solvexa && \
    mkdir -p /data/external-anchors && \
    chown -R solvexa:solvexa /app /data/external-anchors
ENV ZK_ENGINE_DIR=/app/zk-engine
ENV EXTERNAL_ANCHOR_DIR=/data/external-anchors

USER solvexa
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
