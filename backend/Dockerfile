FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml .
COPY src/main src/main
# The cache keeps downloaded libraries between builds, also when a download breaks off halfway.
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -ntp package -Dmaven.test.skip=true

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/target/backend-*.jar backend.jar
RUN mkdir /evidence && chown nobody /evidence
USER nobody
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "backend.jar"]
