FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar /app/app.jar
USER 10001:10001
EXPOSE 8000
ENV SPRING_PROFILES_ACTIVE=deploy \
    PORT=8000 \
    EVAL_ENABLED=false \
    TMS_TEST_ENABLED=false \
    NDR_POLLING_ENABLED=true \
    WRITEBACK_SCHEDULER_ENABLED=true \
    REMINDERS_ENABLED=true \
    OUTREACH_ENABLED=false \
    SPRING_TASK_SCHEDULING_POOL_SIZE=4
ENTRYPOINT ["java","-Duser.timezone=UTC","-jar","/app/app.jar"]