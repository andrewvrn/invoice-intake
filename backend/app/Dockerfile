# Build context: the repository root.
FROM gradle:9.9.4-jdk25 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/libs.versions.toml gradle/
COPY contract contract
COPY backend backend
RUN --mount=type=cache,id=gradle,target=/home/gradle/.gradle,sharing=locked gradle :backend:app:bootJar --no-daemon --console=plain \
 && java -Djarmode=tools -jar backend/app/build/libs/app-0.1.0.jar extract --layers --launcher --destination /layers

FROM eclipse-temurin:25-jre
# The volume takes over the owner of this directory, so the app can write without being root.
RUN useradd --system --uid 10001 --no-create-home app \
 && mkdir -p /data/files && chown -R app /data
WORKDIR /app
# From rarely to often changed, so a code change rebuilds only the last layer.
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER app
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "org.springframework.boot.loader.launch.JarLauncher"]
