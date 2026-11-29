FROM eclipse-temurin:17-jre
WORKDIR /app
COPY build/jars/monolito-base.jar /app/monolito-base.jar
ENTRYPOINT ["java", "-jar", "/app/monolito-base.jar"]
CMD ["servidor", "--jdbc", "jdbc:postgresql://bd-monolito:5432/smartgrid"]
