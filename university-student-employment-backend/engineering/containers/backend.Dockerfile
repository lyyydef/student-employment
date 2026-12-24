FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /source
COPY university-student-employment-backend/ ./
RUN mvn --batch-mode -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 campus \
    && useradd --uid 10001 --gid campus --no-create-home --shell /usr/sbin/nologin campus \
    && install -d -o campus -g campus /app /var/lib/campus-employment/uploads
COPY --from=build /source/employment-server/target/employment-server-0.1.0-SNAPSHOT.jar /app/app.jar
WORKDIR /var/lib/campus-employment
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-Xms128m", "-Xmx384m", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/app.jar"]
