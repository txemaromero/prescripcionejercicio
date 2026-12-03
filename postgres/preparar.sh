#!/usr/bin/env bash
# Mejora 19: base de datos propia de resumen-api (RESUMEN_DB, propiedad de su usuario RESUMEN_DB_USER, sin más
# privilegios). Nadie más que su dueño (y el administrador) puede conectarse a RESUMEN_DB ni a la de app-web
# (POSTGRES_DB). Idempotente: lo ejecuta postgres-admin en cada arranque, también tras cambiar la contraseña en .env.
#
# Instalaciones anteriores (las dos apps en POSTGRES_DB): mueve la tabla de resumen-api y su historial de Flyway a
# RESUMEN_DB, comprueba que han llegado todas las filas y solo entonces los borra de POSTGRES_DB.
# Conexión de administrador en PGHOST, PGUSER y PGPASSWORD (docker-compose.yml).
set -euo pipefail
: "${POSTGRES_DB:?}" "${RESUMEN_DB:?}" "${RESUMEN_DB_USER:?}" "${RESUMEN_DB_PASSWORD:?Define RESUMEN_DB_PASSWORD en .env}"

# admin <base de datos> [opciones de psql...]: SQL como administrador, salida sin adornos
admin() { psql -v ON_ERROR_STOP=1 -qAt -d "$1" "${@:2}"; }
existe() { [[ "$(admin "$1" -c "select to_regclass('public.$2') is not null")" == t ]]; }

admin "$POSTGRES_DB" -v usuario="$RESUMEN_DB_USER" -v clave="$RESUMEN_DB_PASSWORD" -v bd="$RESUMEN_DB" \
      -v principal="$POSTGRES_DB" <<'SQL'
select format('create role %I login', :'usuario')
 where not exists (select from pg_roles where rolname = :'usuario')
\gexec
select format('alter role %I with login nosuperuser nocreatedb nocreaterole noreplication password %L',
              :'usuario', :'clave')
\gexec
select format('create database %I owner %I', :'bd', :'usuario')
 where not exists (select from pg_database where datname = :'bd')
\gexec
select format('revoke connect, temporary on database %I from public', :'bd')
\gexec
select format('revoke connect, temporary on database %I from public', :'principal')
\gexec
SQL
echo "Base de datos $RESUMEN_DB (usuario $RESUMEN_DB_USER) preparada; $POSTGRES_DB solo para su dueño"

if existe "$POSTGRES_DB" resumen_entrenamiento; then
  if existe "$RESUMEN_DB" resumen_entrenamiento; then
    echo "AVISO: resumen_entrenamiento está en $POSTGRES_DB y en $RESUMEN_DB; no se mueve nada (revísalo a mano)" >&2
    exit 0
  fi
  echo "Instalación anterior: se mueven los resúmenes de $POSTGRES_DB a $RESUMEN_DB"
  tablas=(public.resumen_entrenamiento)
  if existe "$POSTGRES_DB" flyway_historial_resumen_api; then tablas+=(public.flyway_historial_resumen_api); fi
  # Copia en una sola transacción, con el usuario de resumen-api como dueño de las tablas
  pg_dump -d "$POSTGRES_DB" --no-owner --no-privileges "${tablas[@]/#/--table=}" \
    | PGUSER="$RESUMEN_DB_USER" PGPASSWORD="$RESUMEN_DB_PASSWORD" \
      psql -v ON_ERROR_STOP=1 -q -d "$RESUMEN_DB" --single-transaction > /dev/null
  antes="$(admin "$POSTGRES_DB" -c 'select count(*) from public.resumen_entrenamiento')"
  despues="$(admin "$RESUMEN_DB" -c 'select count(*) from public.resumen_entrenamiento')"
  if [[ "$antes" != "$despues" ]]; then
    echo "Recuento distinto ($antes en $POSTGRES_DB, $despues en $RESUMEN_DB): no se borra el origen" >&2
    exit 1
  fi
  admin "$POSTGRES_DB" -c "drop table $(IFS=,; echo "${tablas[*]}")"
  echo "Movidos $despues resúmenes (y el historial de Flyway) a $RESUMEN_DB"
fi
