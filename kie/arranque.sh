#!/usr/bin/env bash
# Arranque de KIE Server + Business Central según SEGURIDAD_MODO:
#   bd (por defecto): app-web opera como wbadmin indicando el userId de cada usuario (bypass.auth.user=true).
#   oidc: kie-server.war solo acepta tokens de Keycloak (o basic validado contra Keycloak, que usan Business Central y
#         wbadmin) y cada petición actúa con la identidad del token.
#         - El adaptador habla con Keycloak por la red interna y descubre allí el emisor de los tokens, que es la URL
#           pública (Keycloak arranca con --hostname fijo).
#         - bypass.auth.user=false explícito, porque KIE Server guarda la configuración en su fichero de estado y un
#           true de un arranque anterior seguiría permitiendo suplantar usuarios.
# Business Central conserva siempre su login propio.
set -euo pipefail
cd "$JBOSS_HOME/bin"

CLI=/tmp/kie-seguridad.cli
DESPLIEGUE=/subsystem=keycloak/secure-deployment=kie-server.war
trap 'rm -f "$CLI"' EXIT   # contiene el secreto del cliente

if [[ "${SEGURIDAD_MODO:-bd}" == "oidc" ]]; then
  : "${KEYCLOAK_URL_INTERNA:?Define KEYCLOAK_URL_INTERNA (p. ej. http://keycloak:8080/auth)}"
  : "${KIE_CLIENT_SECRET:?Define KIE_CLIENT_SECRET}"
  REALM="${KEYCLOAK_REALM:-prescripcion}"
  cat > "$CLI" <<EOF
embed-server --server-config=standalone.xml
if (outcome != success) of $DESPLIEGUE:read-resource
  $DESPLIEGUE:add(realm="$REALM", resource=kie-server, auth-server-url="$KEYCLOAK_URL_INTERNA", ssl-required=none, principal-attribute=preferred_username, enable-basic-auth=true, bearer-only=true, use-resource-role-mappings=false)
else
  $DESPLIEGUE:write-attribute(name=realm, value="$REALM")
  $DESPLIEGUE:write-attribute(name=auth-server-url, value="$KEYCLOAK_URL_INTERNA")
  $DESPLIEGUE:write-attribute(name=enable-basic-auth, value=true)
  $DESPLIEGUE:undefine-attribute(name=realm-public-key)
end-if
if (outcome == success) of $DESPLIEGUE/credential=secret:read-resource
  $DESPLIEGUE/credential=secret:write-attribute(name=value, value="$KIE_CLIENT_SECRET")
else
  $DESPLIEGUE/credential=secret:add(value="$KIE_CLIENT_SECRET")
end-if
stop-embedded-server
EOF
  BYPASS=false
else
  cat > "$CLI" <<EOF
embed-server --server-config=standalone.xml
if (outcome == success) of $DESPLIEGUE:read-resource
  $DESPLIEGUE:remove
end-if
stop-embedded-server
EOF
  BYPASS=true
fi

echo ">> Seguridad de KIE Server: modo ${SEGURIDAD_MODO:-bd} (bypass.auth.user=$BYPASS)"
./jboss-cli.sh --file="$CLI" > /dev/null
rm -f "$CLI"   # exec no ejecuta la trampa EXIT
export JAVA_OPTS="${JAVA_OPTS:-} -Dorg.kie.server.bypass.auth.user=$BYPASS"
exec ./start_jbpm-wb.sh
