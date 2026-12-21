# Build any module:  docker build --build-arg MODULE=payroll-service -t payroll-service:1.0.0 .
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /workspace
COPY pom.xml .
COPY config-server/pom.xml config-server/
COPY api-gateway/pom.xml api-gateway/
COPY employee-service/pom.xml employee-service/
COPY payroll-service/pom.xml payroll-service/
COPY notification-service/pom.xml notification-service/
COPY ai-service/pom.xml ai-service/
RUN mvn -q -B -pl ${MODULE} -am dependency:go-offline
COPY . .
RUN mvn -q -B -pl ${MODULE} -am -DskipTests package

FROM eclipse-temurin:21-jre
ARG MODULE
RUN useradd --system --uid 10001 app
WORKDIR /app
COPY --from=build /workspace/${MODULE}/target/${MODULE}-*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
