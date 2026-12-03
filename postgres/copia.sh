#!/usr/bin/env bash
# Mejora 19: copia de seguridad de las dos bases de datos (pg_dump en formato personalizado, comprimido) en una
# carpeta por fecha (UTC) de /copias, con el enlace «ultima» a la más reciente; borra las de más de COPIAS_DIAS días.
# Cada copia se comprueba leyendo su índice. Los datos personales ya están cifrados en las tablas: la clave
# (DATOS_CLAVE) no está en la base de datos ni, por tanto, en las copias.
# Uso: docker compose exec postgres-admin bash /postgres-admin/copia.sh   (copia inmediata)
set -euo pipefail
: "${POSTGRES_DB:?}" "${RESUMEN_DB:?}"
copias="${COPIAS_DIR:-/copias}"

fecha="$(date -u +%Y%m%dT%H%M%SZ)"
parcial="$copias/.$fecha"
mkdir -p "$parcial"
for bd in "$POSTGRES_DB" "$RESUMEN_DB"; do
  pg_dump --format=custom --dbname="$bd" --file="$parcial/$bd.dump"
  pg_restore --list "$parcial/$bd.dump" > /dev/null
done
mv "$parcial" "$copias/$fecha"
ln -sfn "$fecha" "$copias/ultima"

# Conservación: copias de más de COPIAS_DIAS días y restos de copias interrumpidas
find "$copias" -mindepth 1 -maxdepth 1 -type d -name '2*' -mtime +"${COPIAS_DIAS:-14}" -exec rm -rf {} +
find "$copias" -mindepth 1 -maxdepth 1 -type d -name '.2*' -mmin +60 -exec rm -rf {} +
echo "Copia $fecha: $POSTGRES_DB y $RESUMEN_DB, $(du -sh "$copias/$fecha" | cut -f1)"
