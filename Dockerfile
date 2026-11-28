# Etapa 1: Construcción
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace/app

# Copiar archivos de Gradle
COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
COPY src src

# Compilar solo el JAR ejecutable (bootJar). Con "build" Gradle generaba además el
# "-plain.jar" y el COPY con comodín de la etapa 2 apuntaba a dos archivos.
RUN ./gradlew bootJar -x test --no-daemon

# Etapa 2: Ejecución
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Usuario sin privilegios: el contenedor no corre como root
RUN addgroup -S spring && adduser -S spring -G spring

# Copiar el JAR compilado desde la etapa anterior
COPY --from=build --chown=spring:spring /workspace/app/build/libs/*.jar app.jar

# Limita el heap al 75 % de la memoria del contenedor (Render free = 512 MB)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"

USER spring

# Exponer el puerto (Render inyecta PORT; render.yaml lo fija en 8080)
EXPOSE 8080

# Sonda de salud: /actuator/health es publico (ver SecurityConfig)
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD wget -q -O /dev/null "http://localhost:${PORT:-8080}/actuator/health" || exit 1

# Ejecutar
ENTRYPOINT ["java", "-jar", "app.jar"]
