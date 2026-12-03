#!/usr/bin/env bash
# Alternativa manual: importa proceso-bpmn en el repositorio Git interno
# de Business Central para editarlo allí y desplegarlo con Build & Deploy.
#
# Paso previo en Business Central (http://localhost:8080/business-central, wbadmin/wbadmin):
#   Menú → Diseño → Proyectos → espacio MySpace → Añadir proyecto
#     Nombre: exercise-prescription · Group ID: es.prescripcionejercicio · Artifact ID: exercise-prescription
#     Versión: 1.0.0-SNAPSHOT
set -euo pipefail

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi

BC_USER="${KIE_USER:-wbadmin}"
BC_PASSWORD="${KIE_PASSWORD:-wbadmin}"
BC_GIT_URL="${BC_GIT_URL:-http://localhost:8080/business-central/git/MySpace/exercise-prescription}"
DESTINO="${TMPDIR:-/tmp}/exercise-prescription-bc"

URL_CON_CREDENCIALES="${BC_GIT_URL/:\/\//://$BC_USER:$BC_PASSWORD@}"

rm -rf "$DESTINO"
echo ">> Clonando $BC_GIT_URL en $DESTINO"
git clone "$URL_CON_CREDENCIALES" "$DESTINO"

# Sin src/test: el build de Business Central compila también los tests, pero sin las dependencias de
# test (jbpm-test), y fallaría. Los tests del BPMN se ejecutan con el build local de Maven.
echo ">> Copiando proceso-bpmn/ (sin .git, target, src/test ni Maven Wrapper)"
if command -v rsync > /dev/null; then
  rsync -av --exclude ".git/" --exclude "target/" --exclude "src/test/" --exclude ".mvn/" \
    --exclude "mvnw" --exclude "mvnw.cmd" proceso-bpmn/ "$DESTINO/"
else
  # Git Bash en Windows no incluye rsync: copia equivalente con tar
  (cd proceso-bpmn && tar cf - --exclude=./.git --exclude=./target --exclude=./src/test --exclude=./.mvn \
    --exclude=./mvnw --exclude=./mvnw.cmd .) | (cd "$DESTINO" && tar xf -)
fi

cd "$DESTINO"
git rm -r -q --ignore-unmatch src/test
git add -A
if git diff --cached --quiet; then
  echo ">> Sin cambios respecto al repositorio de Business Central"
else
  git commit -m "Importa el proceso asistencial"
  git push origin master
fi

cat <<'FIN'
>> Importación terminada. En Business Central:
   1. Abre MySpace → exercise-prescription (refresca la vista).
   2. Pulsa "Build" y, cuando termine, "Deploy": se crea el contenedor
      exercise-prescription_1.0.0-SNAPSHOT en KIE Server (sample-server).
FIN
