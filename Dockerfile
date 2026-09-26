# Сначала собираем jar; JDK и Maven не попадут в финальный образ.
FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

# Боту не нужен HTTP-порт: он сам обращается к Telegram через long polling.
FROM eclipse-temurin:21-jre-noble
WORKDIR /app
RUN mkdir -p /app/data && chown -R 10001:10001 /app
COPY --from=build /workspace/target/scheduler-bot.jar /app/bot.jar
USER 10001:10001
ENV TZ=Europe/Moscow
ENTRYPOINT ["java", "-jar", "/app/bot.jar"]
