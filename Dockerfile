# the jar is arch-independent, so build natively and only the runtime image is arm64
FROM --platform=$BUILDPLATFORM docker.io/library/eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN sh gradlew --no-daemon dependencies > /dev/null
COPY src src
RUN sh gradlew --no-daemon bootJar -x test

FROM docker.io/library/eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/build/libs/app.jar app.jar
EXPOSE 8090
USER 1000
ENTRYPOINT ["java", "-jar", "app.jar"]
