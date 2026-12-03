#!/usr/bin/env bash
# Mejora 19: servicio postgres-admin. Al arrancar prepara las bases de datos (preparar.sh) y queda sano; después hace
# una copia de seguridad (copia.sh) al momento y cada COPIAS_INTERVALO_HORAS horas.
set -uo pipefail
rm -f /tmp/bases-preparadas

until pg_isready -q -d "$POSTGRES_DB"; do sleep 2; done
if ! bash /postgres-admin/preparar.sh; then
  echo "No se pudieron preparar las bases de datos: resumen-api no arrancará" >&2
  exit 1
fi
touch /tmp/bases-preparadas

while true; do
  bash /postgres-admin/copia.sh || echo "Copia de seguridad fallida; se reintentará en el siguiente intervalo" >&2
  sleep $(( ${COPIAS_INTERVALO_HORAS:-24} * 3600 ))
done
