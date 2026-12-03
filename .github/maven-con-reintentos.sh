#!/usr/bin/env bash
# Maven de un módulo (su wrapper) con hasta 4 intentos y espera creciente, alternando Maven Central y su espejo de
# Google: Maven Central limita a veces las descargas de los ejecutores de GitHub (429). En los intentos con el espejo,
# este sirve tanto la distribución de Maven que descarga el wrapper (MVNW_REPOURL) como las dependencias
# (maven-espejo.xml).
# Uso (desde la raíz del repositorio): bash .github/maven-con-reintentos.sh <módulo> <argumentos de Maven...>
# (wrapper y script se ejecutan con sh/bash: funcionan aunque el repositorio haya perdido el bit de ejecución)
set -uo pipefail
modulo="$1"
shift
espejo="$(cd "$(dirname "$0")" && pwd)/maven-espejo.xml"
url_espejo="https://maven-central.storage-download.googleapis.com/maven2"

for intento in 1 2 3 4; do
  if (( intento % 2 == 0 )); then
    origen="el espejo de Google"
    if MVNW_REPOURL="$url_espejo" sh "./$modulo/mvnw" -B -f "$modulo" -s "$espejo" "$@"; then
      # El wrapper guarda la distribución en una carpeta que depende de la URL de descarga: los pasos siguientes del
      # job, que llaman a mvnw directamente, usan la del espejo (si no, la pedirían otra vez a Maven Central)
      [ -z "${GITHUB_ENV-}" ] || echo "MVNW_REPOURL=$url_espejo" >> "$GITHUB_ENV"
      exit 0
    fi
  else
    origen="Maven Central"
    sh "./$modulo/mvnw" -B -f "$modulo" "$@" && exit 0
  fi
  if (( intento < 4 )); then
    echo "Intento $intento con $origen fallido ($modulo); reintento en $((intento * 30)) s"
    sleep $((intento * 30))
  fi
done
echo "Maven ha fallado 4 veces en $modulo" >&2
exit 1
