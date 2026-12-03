# Mejora 13.8: imagen de app-web. Contexto de construcción = raíz del repositorio, porque app-web
# depende del kjar (mismas clases es.prescripcionejercicio.*), que se compila e instala en la primera etapa.
#   docker compose --profile apps build app-web

# Repositorio Maven de partida (/repository): vacío. La CI sustituye esta etapa por el ~/.m2 del ejecutor, con las
# dependencias ya descargadas y en caché (scripts/e2e/docker-compose.repositorio-maven.yml): así la construcción no
# vuelve a pedir nada a Maven Central (límites 429)
FROM maven:3.9.11-eclipse-temurin-17 AS repositorio-maven
RUN mkdir -p /repository

FROM maven:3.9.11-eclipse-temurin-17 AS construccion
WORKDIR /fuentes
# Lo descargado en la CI desde un espejo de Maven Central lleva el identificador del espejo: sin las marcas de origen
# (_remote.repositories) ni de descargas fallidas (*.lastUpdated), y con los maven-metadata-<espejo>.xml copiados como
# maven-metadata-central.xml, aquí cuenta como de Maven Central y no se vuelve a pedir
RUN --mount=type=bind,from=repositorio-maven,source=/repository,target=/repositorio-de-partida \
    mkdir -p /root/.m2/repository && cp -a /repositorio-de-partida/. /root/.m2/repository/ \
    && find /root/.m2/repository \( -name _remote.repositories -o -name '*.lastUpdated' \) -type f -delete \
    && find /root/.m2/repository -name 'maven-metadata-*.xml' ! -name maven-metadata-central.xml \
         ! -name maven-metadata-local.xml -type f \
         -exec sh -c 'd="$(dirname "$1")"; [ -e "$d/maven-metadata-central.xml" ] || cp "$1" "$d/maven-metadata-central.xml"' _ {} \;
# Primero los pom.xml: las dependencias quedan en caché mientras no cambien
COPY proceso-bpmn/pom.xml proceso-bpmn/pom.xml
COPY app-web/pom.xml app-web/pom.xml
COPY proceso-bpmn/src proceso-bpmn/src
# Maven Central limita a veces las descargas (429): hasta 4 intentos con espera creciente (sin tests, son baratos)
RUN for espera in 0 30 60 90; do sleep $espera; mvn -B -q -f proceso-bpmn/pom.xml install -DskipTests && break; done
COPY app-web/src app-web/src
RUN for espera in 0 30 60 90; do sleep $espera; mvn -B -q -f app-web/pom.xml package -DskipTests && break; done \
    && cp app-web/target/app-web-*.jar /fuentes/app-web.jar

FROM eclipse-temurin:17.0.21.1_2-jre
RUN groupadd --system app && useradd --system --gid app --home-dir /app app
WORKDIR /app
COPY --from=construccion /fuentes/app-web.jar /app/app-web.jar
USER app
EXPOSE 9090
# Liveness: no depende de KIE, Kafka ni el SMTP (su estado se ve en /actuator/health con sesión de admin)
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
    CMD curl -sf http://localhost:9090/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app-web.jar"]
