#!/usr/bin/env bash
# Mejora 19: comprueba que resumen-api tiene su propia base de datos (con su historial de Flyway y un usuario que no
# puede entrar en la de app-web; un resumen publicado por su API llega a ella) y que las copias de seguridad de
# postgres-admin se restauran: cada copia se restaura en una base de datos nueva y se comparan los recuentos con los
# datos en uso (los que deja el checklist E2E y ese resumen).
# Uso (desde la raíz del repositorio, con la pila en marcha): ./scripts/e2e/verificar-bases-y-copias.sh
set -uo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/../.."
set -a; source .env; set +a
POSTGRES_DB="${POSTGRES_DB:-prescripcion}"
POSTGRES_USER="${POSTGRES_USER:-prescripcion}"
RESUMEN_DB="${RESUMEN_DB:-resumenes}"
RESUMEN_DB_USER="${RESUMEN_DB_USER:-resumenes}"
fallos=0

comprobar() {
  local descripcion="$1"
  shift
  if "$@"; then echo "[OK]    $descripcion"; else echo "[FALLO] $descripcion"; fallos=$((fallos + 1)); fi
}
# sql <base de datos> <consulta>: como administrador, dentro del contenedor de PostgreSQL
sql() { docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$1" -qAtc "$2" 2> /dev/null; }
tabla_en() { [[ "$(sql "$1" "select to_regclass('public.$2') is not null")" == t ]]; }
recuento() { sql "$1" "select count(*) from $2"; }

separada() { tabla_en "$RESUMEN_DB" resumen_entrenamiento && ! tabla_en "$POSTGRES_DB" resumen_entrenamiento; }
historiales() {
  tabla_en "$RESUMEN_DB" flyway_historial_resumen_api && tabla_en "$POSTGRES_DB" flyway_historial_app_web \
    && ! tabla_en "$POSTGRES_DB" flyway_historial_resumen_api
}
dueno_sin_privilegios() {
  local dueno
  dueno="$(sql postgres "select pg_get_userbyid(d.datdba) || ':' || case when r.rolsuper then 'administrador'
                         else 'normal' end from pg_database d join pg_roles r on r.oid = d.datdba
                         where d.datname = '$RESUMEN_DB'")"
  [[ "$dueno" == "$RESUMEN_DB_USER:normal" ]]
}
comprobar "resumen_entrenamiento está en $RESUMEN_DB y no en $POSTGRES_DB" separada
comprobar "Cada app tiene su historial de Flyway en su base de datos" historiales
comprobar "El dueño de $RESUMEN_DB es $RESUMEN_DB_USER, sin privilegios de administrador" dueno_sin_privilegios
sin_acceso() {
  ! docker compose exec -T -e PGPASSWORD="$RESUMEN_DB_PASSWORD" postgres \
      psql -h 127.0.0.1 -U "$RESUMEN_DB_USER" -d "$POSTGRES_DB" -c 'select 1' > /dev/null 2>&1
}
comprobar "El usuario de resumen-api no puede conectarse a la base de datos de app-web" sin_acceso
# Un resumen propio (el checklist borra los suyos al probar la supresión de datos): llega por la API a RESUMEN_DB y
# las copias de más abajo tienen al menos una fila que comparar
token="$(curl -sf -H "X-API-Key: ${RESUMEN_API_KEY:-}" -H 'Content-Type: application/json' \
  -d '{"processInstanceId":990019,"nombrePaciente":"Copias","apellidosPaciente":"Verificación",
       "emailPaciente":"copias@example.com","nombrePlan":"Plan de la verificación de copias","duracionSemanas":4,
       "frecuenciaSemanal":2,"ejerciciosSeleccionados":"Caminata suave"}' \
  http://localhost:9091/api/resumenes | python3 -c 'import json, sys; print(json.load(sys.stdin)["tokenAcceso"])')"
en_su_bd() {
  [[ "$token" =~ ^[0-9a-f-]{36}$ ]] \
    && [[ "$(sql "$RESUMEN_DB" "select count(*) from resumen_entrenamiento where token_acceso = '$token'")" == 1 ]]
}
comprobar "Un resumen publicado por la API de resumen-api queda en $RESUMEN_DB" en_su_bd

# Copias: la del arranque de postgres-admin y una inmediata
copias_previas="$(docker compose exec -T postgres-admin bash -c 'ls -d /copias/2* 2> /dev/null | wc -l')"
comprobar "postgres-admin hizo una copia al arrancar" test "${copias_previas:-0}" -ge 1
comprobar "Copia inmediata de las dos bases de datos" \
  docker compose exec -T postgres-admin bash /postgres-admin/copia.sh
comprobar "La última copia tiene $POSTGRES_DB.dump y $RESUMEN_DB.dump" \
  docker compose exec -T postgres-admin bash -c "test -s /copias/ultima/$POSTGRES_DB.dump && test -s /copias/ultima/$RESUMEN_DB.dump"

# Restauración en bases de datos nuevas (las de las apps no se tocan) y comparación con los datos en uso
for par in "$RESUMEN_DB:restauracion_resumenes:resumen_entrenamiento" \
           "$POSTGRES_DB:restauracion_app_web:email_envio evento_auditoria sesion_entrenamiento ejercicio"; do
  IFS=: read -r origen destino tablas <<< "$par"
  if bash scripts/restaurar-copia.sh "$origen" ultima "$destino" > "/tmp/restauracion-$destino.log" 2>&1; then
    for t in $tablas; do
      vivo="$(recuento "$origen" "$t")"
      restaurado="$(recuento "$destino" "$t")"
      comprobar "Copia de $origen restaurada: $t con $restaurado filas (en uso: $vivo)" \
        test -n "$restaurado" -a "$restaurado" == "$vivo"
    done
  else
    comprobar "Restauración de $origen en $destino ($(tail -c 300 "/tmp/restauracion-$destino.log"))" false
  fi
  sql postgres "drop database if exists $destino" > /dev/null
done

echo
if (( fallos > 0 )); then
  echo "RESUMEN: $fallos comprobaciones de bases de datos y copias fallidas"
  exit 1
fi
echo "RESUMEN: bases de datos separadas y copias restaurables"
