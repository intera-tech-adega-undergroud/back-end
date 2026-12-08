FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY Intera/adegaunderground/adegaunderground/pom.xml ./pom.xml
COPY Intera/adegaunderground/adegaunderground/src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/target/*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
