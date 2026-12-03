# Imagen de KIE Server + Business Central 7.73 con soporte opcional de Keycloak (punto 7 del plan de mejoras).
# Añade a la imagen oficial el adaptador de Keycloak para WildFly 23 y una configuración de Elytron que ofrece a la
# vez el mecanismo KEYCLOAK (para kie-server.war en modo oidc) y BASIC/FORM contra el realm propio (Business
# Central y kie-server.war en modo bd). El modo se elige al arrancar con SEGURIDAD_MODO (ver arranque.sh).
FROM quay.io/kiegroup/jbpm-server-full:7.73.0.Final

# Versión del adaptador de la época de WildFly 23 (los posteriores apuntan a versiones más nuevas de WildFly) y su
# SHA-1 publicado en Maven Central: se instala exactamente el adaptador probado
ARG ADAPTADOR_KEYCLOAK=13.0.1
ARG ADAPTADOR_SHA1=18cca0ba0af8f214d30141d818146d56b1b10954

# Maven Central devuelve a veces errores puntuales, incluso 404 de ficheros que existen (ya ocurrió en la CI): hasta
# 3 rondas por Maven Central y un espejo, y comprobación del SHA-1 antes de instalar
RUN ruta="org/keycloak/keycloak-wildfly-adapter-dist/${ADAPTADOR_KEYCLOAK}/keycloak-wildfly-adapter-dist-${ADAPTADOR_KEYCLOAK}.zip"; \
    for ronda in 1 2 3; do \
      for repositorio in https://repo.maven.apache.org/maven2 \
                         https://maven-central.storage-download.googleapis.com/maven2; do \
        curl -sfL -o /tmp/adaptador.zip "$repositorio/$ruta" \
          && echo "${ADAPTADOR_SHA1}  /tmp/adaptador.zip" | sha1sum -c --status - && break 2; \
      done; \
      echo "Descarga del adaptador fallida (ronda $ronda); reintento en 10 s"; sleep 10; \
    done; \
    echo "${ADAPTADOR_SHA1}  /tmp/adaptador.zip" | sha1sum -c - \
    && unzip -q -o /tmp/adaptador.zip -d "$JBOSS_HOME" \
    && rm /tmp/adaptador.zip

COPY --chown=jboss:jboss elytron-keycloak.cli arranque.sh $JBOSS_HOME/bin/

RUN chmod +x "$JBOSS_HOME/bin/arranque.sh" \
    && "$JBOSS_HOME/bin/jboss-cli.sh" --file="$JBOSS_HOME/bin/adapter-elytron-install-offline.cli" \
    && "$JBOSS_HOME/bin/jboss-cli.sh" --file="$JBOSS_HOME/bin/elytron-keycloak.cli" \
    && rm -rf "$JBOSS_HOME/standalone/configuration/standalone_xml_history" "$JBOSS_HOME/standalone/log/"*

CMD ["./arranque.sh"]
