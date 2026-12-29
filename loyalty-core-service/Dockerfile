# syntax=docker/dockerfile:1
# Build from the repository root: docker build -f loyalty-core-service/Dockerfile .

FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -ntp -pl loyalty-core-service -am package -DskipTests \
 && java -Djarmode=tools -jar loyalty-core-service/target/loyalty-core-service-*.jar \
      extract --layers --launcher --destination /layers

# Debian-family base on purpose: the gRPC and Netty natives target glibc, not Alpine's musl.
FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
# Group 0 keeps the image compatible with OpenShift, which assigns a random user id.
USER 10001:0
EXPOSE 8080 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=3s --start-period=90s --retries=6 \
  CMD ["curl", "--fail", "--silent", "--output", "/dev/null", "http://localhost:8080/readyz"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
