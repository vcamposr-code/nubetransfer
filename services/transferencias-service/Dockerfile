# Imagen de transferencias-service. Se construye en dos etapas:
#  1) "build": compila con Maven y Java 11 (no hace falta tener Maven instalado en la EC2)
#  2) imagen final: solo el JRE 11 y el .jar, ejecutado con un usuario sin privilegios
FROM maven:3.9-eclipse-temurin-11 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline || true
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:11-jre
RUN useradd --system --uid 10001 app
WORKDIR /app
COPY --from=build /src/target/app.jar /app/app.jar
USER 10001
EXPOSE 8082
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
