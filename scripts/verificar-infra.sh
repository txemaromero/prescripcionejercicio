#!/usr/bin/env bash
# Comprueba los criterios de aceptación de la infraestructura contra los contenedores levantados con
# `docker compose up -d`: Business Central, KIE Server (200), Kafka en 9092 y PostgreSQL (prescripcion y, desde la
# mejora 19, la base de datos de resumen-api que prepara postgres-admin).
set -uo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash (Windows): no convertir /opt/... en rutas de Windows al llamar a docker

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi

KIE_SERVER_URL="${KIE_SERVER_URL:-http://localhost:8080/kie-server/services/rest/server}"
KIE_USER="${KIE_USER:-wbadmin}"
KIE_PASSWORD="${KIE_PASSWORD:-wbadmin}"
POSTGRES_DB="${POSTGRES_DB:-prescripcion}"
POSTGRES_USER="${POSTGRES_USER:-prescripcion}"
RESUMEN_DB="${RESUMEN_DB:-resumenes}"
fallos=0

comprobar() {
  local descripcion="$1"; shift
  if "$@"; then echo "[OK]    $descripcion"; else echo "[FALLO] $descripcion"; fallos=$((fallos + 1)); fi
}

# Autenticación ante KIE Server: básica de wbadmin en modo bd; en modo oidc (solo tokens), el token de wbadmin
# pedido a Keycloak (publicado en este equipo; el emisor es siempre su URL pública)
KEYCLOAK_URL_LOCAL="${KEYCLOAK_URL_LOCAL:-http://localhost:8180/auth}"
token_de() {
  curl -s -d grant_type=password -d client_id=kie-server -d "client_secret=${KIE_CLIENT_SECRET:-}" \
       --data-urlencode "username=$1" --data-urlencode "password=$2" \
       "$KEYCLOAK_URL_LOCAL/realms/${KEYCLOAK_REALM:-prescripcion}/protocol/openid-connect/token" \
    | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}
cabecera_kie() {
  if [[ "${SEGURIDAD_MODO:-bd}" == "oidc" ]]; then
    echo "Authorization: Bearer $(token_de "$KIE_USER" "$KIE_PASSWORD")"
  else
    echo "Authorization: Basic $(printf '%s' "$KIE_USER:$KIE_PASSWORD" | base64 | tr -d '\n')"
  fi
}
codigo_http() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

bc_responde() { [[ "$(codigo_http -L http://localhost:8080/business-central/)" == "200" ]]; }
kie_responde() { [[ "$(codigo_http -H "$(cabecera_kie)" -H 'Accept: application/json' "$KIE_SERVER_URL")" == "200" ]]; }
kafka_acepta() {
  docker compose exec -T kafka /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092 >/dev/null 2>&1
}
psql_conecta() {
  [[ "$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -tAc 'select 1' 2>/dev/null)" == *1* ]]
}

bd_resumenes_lista() {
  [[ "$(docker compose ps --format '{{.Health}}' postgres-admin 2>/dev/null)" == healthy ]] \
    && [[ "$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$RESUMEN_DB" -tAc 'select 1' 2>/dev/null)" == *1* ]]
}

docker compose ps
comprobar "Business Central responde en http://localhost:8080/business-central" bc_responde
comprobar "GET $KIE_SERVER_URL -> 200" kie_responde
comprobar "Kafka acepta conexiones en localhost:9092" kafka_acepta
comprobar "psql conecta a la base de datos $POSTGRES_DB" psql_conecta
comprobar "postgres-admin ha preparado la base de datos $RESUMEN_DB de resumen-api" bd_resumenes_lista

if (( fallos > 0 )); then
  echo "$fallos comprobación(es) fallida(s). KIE Server tarda varios minutos en arrancar: revisa 'docker compose logs -f kie'."
  exit 1
fi
echo "Infraestructura lista."
