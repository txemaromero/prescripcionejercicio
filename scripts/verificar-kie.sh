#!/usr/bin/env bash
# Prueba de humo del criterio F2: inicia una instancia del proceso por REST, comprueba que `medico` ve la tarea
# «Evaluación médica» como propietario potencial y aborta la instancia.
#   SEGURIDAD_MODO=bd (por defecto): como wbadmin con ?user= (requiere bypass.auth.user=true en el servidor).
#   SEGURIDAD_MODO=oidc: con tokens de Keycloak de medico y fisio1; comprueba además que fisio1 no ve la tarea ni
#   puede suplantar a medico con ?user=medico (bypass desactivado).
# Requiere el contenedor desplegado (scripts/deploy-kjar.sh).
set -euo pipefail

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi

KIE_SERVER_URL="${KIE_SERVER_URL:-http://localhost:8080/kie-server/services/rest/server}"
KIE_USER="${KIE_USER:-wbadmin}"
KIE_PASSWORD="${KIE_PASSWORD:-wbadmin}"
KIE_CONTAINER_ID="${KIE_CONTAINER_ID:-exercise-prescription_1.0.0-SNAPSHOT}"
KIE_PROCESS_ID="${KIE_PROCESS_ID:-exercise-prescription.PrescripcionEjercicio}"
MODO="${SEGURIDAD_MODO:-bd}"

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
kie_token() { local token="$1"; shift; curl -s -H "Authorization: Bearer $token" -H 'Accept: application/json' "$@"; }
contiene_instancia() { grep -qE "\"task-proc-inst-id\" *: *$1([^0-9]|$)" <<< "$2"; }

PID="$(kie -X POST "$KIE_SERVER_URL/containers/$KIE_CONTAINER_ID/processes/$KIE_PROCESS_ID/instances" -d '{}')"
if ! [[ "$PID" =~ ^[0-9]+$ ]]; then echo "No se pudo iniciar el proceso: $PID"; exit 1; fi
echo ">> Instancia iniciada: $PID (modo $MODO)"
CONSULTA="$KIE_SERVER_URL/queries/tasks/instances/pot-owners?page=0&pageSize=1000"
fallos=0

if [[ "$MODO" == "oidc" ]]; then
  TOKEN_MEDICO="$(token_de medico "${USER_MEDICO_PASSWORD:-medico}")"
  TOKEN_FISIO1="$(token_de fisio1 "${USER_FISIO1_PASSWORD:-fisio1}")"
  if [[ -z "$TOKEN_MEDICO" || -z "$TOKEN_FISIO1" ]]; then
    echo "[FALLO] No se obtuvieron los tokens de Keycloak ($KEYCLOAK_URL_LOCAL, realm ${KEYCLOAK_REALM:-prescripcion})"; fallos=1
  else
    TAREAS="$(kie_token "$TOKEN_MEDICO" "$CONSULTA")"
    TAREAS_FISIO1="$(kie_token "$TOKEN_FISIO1" "$CONSULTA")"
    SUPLANTACION="$(kie_token "$TOKEN_FISIO1" "$CONSULTA&user=medico")"
    if contiene_instancia "$PID" "$TAREAS" && grep -q 'Evaluaci' <<< "$TAREAS"; then
      echo "[OK] medico (con su token) ve la tarea «Evaluación médica» de la instancia $PID"
    else
      echo "[FALLO] medico no ve la tarea de la instancia $PID. Respuesta:"; echo "$TAREAS"; fallos=1
    fi
    if contiene_instancia "$PID" "$TAREAS_FISIO1"; then
      echo "[FALLO] fisio1 ve la tarea de evaluación médica"; fallos=1
    else
      echo "[OK] fisio1 (con su token) no ve la tarea de evaluación médica"
    fi
    if contiene_instancia "$PID" "$SUPLANTACION"; then
      echo "[FALLO] fisio1 suplanta a medico con ?user=medico: bypass.auth.user sigue activo"; fallos=1
    else
      echo "[OK] fisio1 no puede suplantar a medico con ?user=medico (bypass desactivado)"
    fi
  fi
else
  TAREAS="$(kie "$CONSULTA&user=medico")"
  TAREAS_FISIO1="$(kie "$CONSULTA&user=fisio1")"
  if contiene_instancia "$PID" "$TAREAS" && grep -q 'Evaluaci' <<< "$TAREAS"; then
    echo "[OK] medico ve la tarea «Evaluación médica» de la instancia $PID"
  else
    echo "[FALLO] medico no ve la tarea de la instancia $PID. Respuesta:"; echo "$TAREAS"
    echo "Comprueba que kie arrancó en modo bd (bypass.auth.user=true) y, si el UserGroupCallback exige usuarios"
    echo "existentes, ejecuta ./scripts/kie-add-users.sh (ver README)."
    fallos=1
  fi
  if contiene_instancia "$PID" "$TAREAS_FISIO1"; then
    echo "[AVISO] fisio1 también ve la tarea: KIE Server resuelve grupos de wbadmin; la app filtra por TaskName."
  else
    echo "[OK] fisio1 no ve la tarea de evaluación médica"
  fi
fi

kie -X DELETE "$KIE_SERVER_URL/containers/$KIE_CONTAINER_ID/processes/instances/$PID" > /dev/null
echo ">> Instancia $PID abortada"
exit "$fallos"
