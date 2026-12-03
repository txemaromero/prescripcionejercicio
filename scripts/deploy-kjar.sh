#!/usr/bin/env bash
# Construye el kjar de proceso-bpmn y lo despliega en KIE Server (contenedor Docker "kie").
# Idempotente: si el contenedor KIE ya existe, lo elimina y lo vuelve a crear.
#
# Uso: ./scripts/deploy-kjar.sh            (desde la raíz del repositorio, con `docker compose up -d` hecho)
#      ./scripts/deploy-kjar.sh --sin-build (reutiliza proceso-bpmn/target sin recompilar)
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash (Windows): no convertir rutas del contenedor

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi

KIE_SERVER_URL="${KIE_SERVER_URL:-http://localhost:8080/kie-server/services/rest/server}"
KIE_USER="${KIE_USER:-wbadmin}"
KIE_PASSWORD="${KIE_PASSWORD:-wbadmin}"
KIE_CONTAINER_ID="${KIE_CONTAINER_ID:-exercise-prescription_1.0.0-SNAPSHOT}"

GROUP_ID="es.prescripcionejercicio"
ARTIFACT_ID="exercise-prescription"
VERSION="1.0.0-SNAPSHOT"
JAR="proceso-bpmn/target/${ARTIFACT_ID}-${VERSION}.jar"
REPO_DIR="/opt/jboss/.m2/repository/es/prescripcionejercicio/${ARTIFACT_ID}/${VERSION}"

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
kie() { curl -s -H "$(cabecera_kie)" -H 'Accept: application/json' -H 'Content-Type: application/json' "$@"; }

# 1. Construcción e instalación local del kjar (ejecuta también los tests del BPMN)
if [[ "${1:-}" != "--sin-build" ]]; then
  echo ">> Construyendo el kjar (mvn clean install)"
  # Dependencias con reintentos (Maven Central limita a veces las descargas: 429); la construcción, con los tests
  # del BPMN, una sola vez
  for espera in 0 30 60 90; do
    sleep "$espera"
    (cd proceso-bpmn && sh ./mvnw -B -q dependency:go-offline) && break
    echo ">> Descarga de dependencias fallida; reintento"
  done
  (cd proceso-bpmn && sh ./mvnw -B -q clean install)
fi
[[ -f "$JAR" ]] || { echo "No existe $JAR"; exit 1; }

# 2. Espera a que KIE Server responda
echo ">> Esperando a KIE Server en $KIE_SERVER_URL"
for i in $(seq 1 60); do
  if [[ "$(curl -s -o /dev/null -w '%{http_code}' -H "$(cabecera_kie)" "$KIE_SERVER_URL")" == "200" ]]; then break; fi
  if (( i == 60 )); then echo "KIE Server no responde"; exit 1; fi
  sleep 5
done

# 3. Copia jar + pom al repositorio Maven del contenedor (como usuario jboss, vía stdin)
echo ">> Copiando el kjar a $REPO_DIR"
docker compose exec -T kie mkdir -p "$REPO_DIR"
docker compose exec -T kie sh -c "cat > '$REPO_DIR/${ARTIFACT_ID}-${VERSION}.jar'" < "$JAR"
docker compose exec -T kie sh -c "cat > '$REPO_DIR/${ARTIFACT_ID}-${VERSION}.pom'" < proceso-bpmn/pom.xml
# Metadatos del SNAPSHOT instalado localmente (como en un repositorio Maven generado por "mvn install")
METADATOS="${HOME}/.m2/repository/es/prescripcionejercicio/${ARTIFACT_ID}/${VERSION}/maven-metadata-local.xml"
if [[ -f "$METADATOS" ]]; then
  docker compose exec -T kie sh -c "cat > '$REPO_DIR/maven-metadata-local.xml'" < "$METADATOS"
fi

# 4. Si el contenedor KIE existe, se elimina (respuesta capturada: con pipefail, "curl | grep -q" puede fallar)
CONTENEDORES="$(kie "$KIE_SERVER_URL/containers")"
if grep -q "\"container-id\" *: *\"$KIE_CONTAINER_ID\"" <<< "$CONTENEDORES"; then
  echo ">> Eliminando el contenedor existente $KIE_CONTAINER_ID"
  kie -X DELETE "$KIE_SERVER_URL/containers/$KIE_CONTAINER_ID" > /dev/null
fi

# 5. Creación del contenedor
echo ">> Creando el contenedor $KIE_CONTAINER_ID ($GROUP_ID:$ARTIFACT_ID:$VERSION)"
CUERPO="{\"container-id\":\"$KIE_CONTAINER_ID\",\"release-id\":{\"group-id\":\"$GROUP_ID\",\"artifact-id\":\"$ARTIFACT_ID\",\"version\":\"$VERSION\"}}"
RESPUESTA="$(kie -X PUT "$KIE_SERVER_URL/containers/$KIE_CONTAINER_ID" -d "$CUERPO")"
if ! grep -q '"SUCCESS"' <<< "$RESPUESTA"; then
  echo "Error al crear el contenedor:"; echo "$RESPUESTA"; exit 1
fi

# 6. Comprobación del estado
ESTADO="$(kie "$KIE_SERVER_URL/containers/$KIE_CONTAINER_ID")"
if grep -q '"status" *: *"STARTED"' <<< "$ESTADO"; then
  echo ">> Contenedor $KIE_CONTAINER_ID en estado STARTED"
else
  echo "El contenedor no está STARTED:"; echo "$ESTADO"; exit 1
fi
echo ">> Contenedores desplegados:"
kie "$KIE_SERVER_URL/containers" | grep -E '"(container-id|status)"'
