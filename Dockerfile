# Builds one service of the platform. Choose it with --build-arg SERVICE=payment-service|risk-service.
ARG SERVICE

FROM maven:3.9-eclipse-temurin-25 AS build
ARG SERVICE
WORKDIR /src
COPY pom.xml .
COPY payment-service/pom.xml payment-service/
COPY risk-service/pom.xml risk-service/
# Download dependencies in their own layer, so source changes don't re-download them.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${SERVICE} -am dependency:go-offline
COPY payment-service/src payment-service/src
COPY risk-service/src risk-service/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${SERVICE} -am package -DskipTests \
 && cp ${SERVICE}/target/*.jar /app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 app
USER app
WORKDIR /app
COPY --from=build /app.jar app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
