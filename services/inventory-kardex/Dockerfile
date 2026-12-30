FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./pom.xml
COPY services/identity-tenant/pom.xml ./services/identity-tenant/pom.xml
COPY services/store-config/pom.xml ./services/store-config/pom.xml
COPY services/service-registry/pom.xml ./services/service-registry/pom.xml
COPY services/visual-catalog/pom.xml ./services/visual-catalog/pom.xml
COPY services/inventory-kardex/pom.xml ./services/inventory-kardex/pom.xml
COPY services/pos-sales/pom.xml ./services/pos-sales/pom.xml
COPY services/expenses-waste/pom.xml ./services/expenses-waste/pom.xml
COPY services/promotion-rules/pom.xml ./services/promotion-rules/pom.xml
COPY services/storefront-orders/pom.xml ./services/storefront-orders/pom.xml
COPY services/analytics-audit/pom.xml ./services/analytics-audit/pom.xml
COPY services/ai-assistant/pom.xml ./services/ai-assistant/pom.xml
COPY contracts/proto ./contracts/proto
COPY contracts/openapi ./contracts/openapi
COPY services/inventory-kardex/src ./services/inventory-kardex/src
RUN mvn -B -ntp -pl services/inventory-kardex -am -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /app app
WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/services/inventory-kardex/target/inventory-kardex-0.1.0-SNAPSHOT.jar /app/app.jar
USER 10001:10001
EXPOSE 8084
HEALTHCHECK --interval=30s --timeout=3s --start-period=45s --retries=3 CMD curl -fsS http://127.0.0.1:8084/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
