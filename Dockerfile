FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml .
COPY .mvn .mvn
COPY src src
RUN mvn --batch-mode --no-transfer-progress clean verify

FROM eclipse-temurin:17.0.13_11-jre
RUN useradd --system --uid 10001 app && mkdir /data && chown app /data
COPY --from=build /src/target/*-all.jar /app/waitlist.jar
USER app
ENV WAITLIST_JOURNAL=/data/waitlist.journal
EXPOSE 9464
ENTRYPOINT ["java", "-jar", "/app/waitlist.jar"]
