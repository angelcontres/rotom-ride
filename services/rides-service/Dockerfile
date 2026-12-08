# Build context: raíz del repo (el pom genera stubs desde ../../proto).
# En docker-compose.yml: build.context=. , dockerfile=services/rides-service/Dockerfile
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace/services/rides-service
COPY proto /workspace/proto
COPY services/rides-service/pom.xml .
COPY services/rides-service/src ./src
RUN mvn -DskipTests package \
    && curl -fsSL -o /workspace/opentelemetry-javaagent.jar https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v2.11.0/opentelemetry-javaagent.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/services/rides-service/target/*.jar app.jar
COPY --from=build /workspace/opentelemetry-javaagent.jar opentelemetry-javaagent.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
