FROM eclipse-temurin:17-jre
ARG JAR
WORKDIR /app
COPY build/jars/${JAR} /app/app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
