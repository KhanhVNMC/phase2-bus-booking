FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
# Dependencies and plugins in their own layer: rebuilt only when pom.xml changes,
# so cached builds (CI uses the GitHub Actions cache) skip Maven Central.
# go-offline alone misses some artifacts; a build with a placeholder test pulls the rest
# (including the Surefire JUnit provider). Verified: the full build then runs with -o.
RUN mkdir -p src/test/java \
	&& echo 'class WarmupTest { @org.junit.jupiter.api.Test void warmup() {} }' > src/test/java/WarmupTest.java \
	&& mvn -B -ntp dependency:go-offline package \
	&& rm -rf src target
COPY docs/openapi.json docs/openapi.json
COPY src src
RUN mvn -B -ntp package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app/target/busbooking-1.0-SNAPSHOT.jar app.jar
COPY entrypoint.sh entrypoint.sh
RUN chmod +x entrypoint.sh
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["./entrypoint.sh"]
