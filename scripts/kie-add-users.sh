#!/usr/bin/env bash
# Opcional: añade medico, fisio1, fisio2 y admin al ApplicationRealm del contenedor KIE.
# Solo es necesario si el UserGroupCallback del servidor exige que los usuarios existan
# (síntoma: scripts/verificar-kie.sh no encuentra la tarea para medico). Los usuarios ya
# presentes en application-users.properties no se modifican. Reinicia el contenedor al terminar.
set -euo pipefail
export MSYS_NO_PATHCONV=1

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi

CONF=/opt/jboss/wildfly/standalone/configuration
clave_de() {
  case "$1" in
    medico) echo "${USER_MEDICO_PASSWORD:-medico}" ;;
    fisio1) echo "${USER_FISIO1_PASSWORD:-fisio1}" ;;
    fisio2) echo "${USER_FISIO2_PASSWORD:-fisio2}" ;;
    admin)  echo "${USER_ADMIN_PASSWORD:-admin}" ;;
  esac
}

for usuario in medico fisio1 fisio2 admin; do
  if docker compose exec -T kie grep -q "^${usuario}=" "$CONF/application-users.properties"; then
    echo ">> $usuario ya existe en el realm; no se modifica"
  else
    docker compose exec -T kie /opt/jboss/wildfly/bin/add-user.sh -s -a -u "$usuario" -p "$(clave_de "$usuario")" -g user
    echo ">> $usuario añadido al ApplicationRealm (rol user)"
  fi
done
echo ">> Reiniciando el contenedor kie"
docker compose restart kie
echo ">> Tras el reinicio, vuelve a ejecutar ./scripts/deploy-kjar.sh --sin-build"
