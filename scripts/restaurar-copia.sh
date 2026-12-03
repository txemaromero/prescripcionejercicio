#!/usr/bin/env bash
# Mejora 19: restaura una base de datos desde una copia de seguridad de postgres-admin (volumen copias-bd).
# Uso: ./scripts/restaurar-copia.sh <base-de-datos> [copia] [destino]
#   base de datos: la copiada (POSTGRES_DB de app-web o RESUMEN_DB de resumen-api)
#   copia:   carpeta de la copia (p. ej. 20261201T030000Z) o «ultima» (por defecto)
#   destino: base de datos en la que se restaura (por defecto, la misma; se crea si no existe). Si es la de una app
#            que está en marcha en un contenedor, la app se detiene durante la restauración y se arranca después.
# Copias disponibles: docker compose exec postgres-admin ls /copias
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash (Windows): no convertir /copias/... en rutas de Windows
cd "$(dirname "$0")/.."
if [[ -f .env ]]; then set -a; source .env; set +a; fi

bd="${1:?Uso: ./scripts/restaurar-copia.sh <base-de-datos> [copia] [destino]}"
copia="${2:-ultima}"
destino="${3:-$bd}"
if [[ ! "$bd$copia$destino" =~ ^[A-Za-z0-9_]+$ ]]; then
  echo "Nombres de base de datos y de copia: solo letras, números y _" >&2
  exit 1
fi
fichero="/copias/$copia/$bd.dump"
if ! docker compose exec -T postgres-admin test -f "$fichero"; then
  echo "No existe la copia $fichero (copias: docker compose exec postgres-admin ls /copias)" >&2
  exit 1
fi

# La app que usa la base de datos de destino no debe escribir en ella mientras se restaura
app=""
[[ "$destino" == "${POSTGRES_DB:-prescripcion}" ]] && app=app-web
[[ "$destino" == "${RESUMEN_DB:-resumenes}" ]] && app=resumen-api
detenida=""
if [[ -n "$app" && -n "$(docker compose ps -q --status running "$app" 2> /dev/null)" ]]; then
  docker compose stop "$app"
  detenida="$app"
elif [[ -n "$app" ]]; then
  echo "AVISO: si $app se ejecuta fuera de Docker (Maven), detenla antes de restaurar $destino" >&2
fi

docker compose exec -T -e DESTINO="$destino" -e FICHERO="$fichero" postgres-admin bash -c '
  set -euo pipefail
  if [[ -z "$(psql -d postgres -qAtc "select 1 from pg_database where datname = '"'"'$DESTINO'"'"'")" ]]; then
    createdb --template=template0 "$DESTINO"
  fi
  pg_restore --dbname="$DESTINO" --clean --if-exists --single-transaction --exit-on-error "$FICHERO"'

if [[ -n "$detenida" ]]; then docker compose start "$detenida"; fi
echo "Restaurada la copia $copia de $bd en $destino"
