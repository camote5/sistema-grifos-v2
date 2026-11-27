# API (Spring Boot, Java 21). Contexto de construcción: la raíz del repo (codigo/),
# porque Maven copia las migraciones desde datos/migraciones al compilar.

FROM eclipse-temurin:25-jdk AS construccion
WORKDIR /fuente
COPY api/ api/
COPY datos/migraciones/ datos/migraciones/
WORKDIR /fuente/api
# Las pruebas necesitan PostgreSQL y ya corren en CI; aquí solo se empaqueta.
RUN --mount=type=cache,target=/root/.m2 \
    chmod +x mvnw && ./mvnw -q -B -DskipTests package && \
    cp target/*.jar /fuente/app.jar

FROM eclipse-temurin:25-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && \
    rm -rf /var/lib/apt/lists/* && \
    useradd --system --uid 10001 --no-create-home grifo
WORKDIR /app
COPY --from=construccion /fuente/app.jar app.jar
USER grifo
ENV TZ=America/Lima \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.io.tmpdir=/tmp"
EXPOSE 8081
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD curl -fsS http://127.0.0.1:8081/api/salud || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
