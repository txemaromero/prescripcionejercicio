#!/usr/bin/env bash
# Mejora 17: comprueba la pila de observabilidad (perfil "observabilidad") con tráfico real, después del checklist
# E2E: el endpoint de métricas exige su token; Prometheus lee app-web, resumen-api y el motor de KIE Server; Tempo
# tiene trazas que cruzan app-web y resumen-api y que siguen a los eventos por Kafka; Loki tiene los logs ECS con el
# traceId que enlaza con Tempo, y Grafana tiene sus tres orígenes de datos y el panel del proyecto.
# Uso (desde la raíz del repositorio, con .env y TRAZAS_EXPORTAR=true): ./scripts/e2e/verificar-observabilidad.sh
set -uo pipefail
cd "$(dirname "$0")/../.."
set -a; source .env; set +a

PROM=http://localhost:9099
LOKI=http://localhost:3100
TEMPO=http://localhost:3200
GRAFANA=http://localhost:3000
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fallos=0

ok()    { echo "[OK]    $1"; }
fallo() { echo "[FALLO] $1"; fallos=$((fallos + 1)); }
# esperar <descripción> <intentos (cada 5 s)> <comando...>
esperar() {
  local descripcion=$1 intentos=$2
  shift 2
  for _ in $(seq 1 "$intentos"); do
    if "$@" 2> "$TMP/error"; then ok "$descripcion"; return 0; fi
    sleep 5
  done
  fallo "$descripcion ($(tail -c 300 "$TMP/error"))"
  return 1
}

codigo() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

# ---- Endpoint de métricas de las apps
for app in "app-web 9090" "resumen-api 9091"; do
  set -- $app
  if [[ "$(codigo "http://localhost:$2/actuator/prometheus")" == 401 \
        && "$(codigo -H "Authorization: Bearer otro" "http://localhost:$2/actuator/prometheus")" == 401 \
        && "$(codigo -H "Authorization: Bearer $METRICAS_TOKEN" "http://localhost:$2/actuator/prometheus")" == 200 ]]; then
    ok "$1: /actuator/prometheus solo con METRICAS_TOKEN"
  else
    fallo "$1: /actuator/prometheus debería exigir METRICAS_TOKEN"
  fi
done

# ---- Prometheus
objetivos_arriba() {
  curl -sf "$PROM/api/v1/targets" | python3 -c '
import json, sys
objetivos = json.load(sys.stdin)["data"]["activeTargets"]
estado = {t["labels"]["job"]: t["health"] + (" " + t["lastError"] if t.get("lastError") else "") for t in objetivos}
if not all(estado.get(j) == "up" for j in ("app-web", "resumen-api", "kie-server")):
    sys.exit("objetivos: %s" % estado)'
}
# positiva <PromQL>: la suma del resultado es mayor que 0
positiva() {
  curl -sf -G "$PROM/api/v1/query" --data-urlencode "query=$1" | python3 -c '
import json, sys
r = json.load(sys.stdin)["data"]["result"]
total = sum(float(x["value"][1]) for x in r)
if total <= 0:
    sys.exit("sin datos para " + sys.argv[1])' "$1"
}
esperar "Prometheus lee app-web, resumen-api y KIE Server" 36 objetivos_arriba
esperar "Métricas del proceso en app-web: casos iniciados, tareas completadas y correos enviados" 12 positiva \
  'sum(prescripcion_eventos_total{accion="PROCESO_INICIADO"}) * sum(prescripcion_tareas_completadas_total) * sum(prescripcion_notificaciones_total{estado="ENVIADO"})'
esperar "Métricas del motor de KIE Server: instancias iniciadas y tareas completadas" 12 positiva \
  'sum(kie_server_process_instance_started_total) * sum(kie_server_task_completed_total)'
esperar "Métricas HTTP: app-web llama a KIE Server y resumen-api atiende /api/resumenes" 12 positiva \
  'sum(http_client_requests_seconds_count{application="app-web",client_name="kie"}) * sum(http_server_requests_seconds_count{application="resumen-api",uri="/api/resumenes"})'

# ---- Tempo
# hay_traza <TraceQL> <fichero>: guarda el id de la primera traza que cumple la consulta
hay_traza() {
  curl -sf -G "$TEMPO/api/search" --data-urlencode "q=$1" --data-urlencode limit=5 \
    --data-urlencode "start=$(( $(date +%s) - 7200 ))" --data-urlencode "end=$(( $(date +%s) + 60 ))" \
    | python3 -c '
import json, sys
trazas = json.load(sys.stdin).get("traces") or []
if not trazas:
    sys.exit("ninguna traza")
print(trazas[0]["traceID"])' > "$2"
}
esperar "Tempo: traza de la publicación que cruza app-web y resumen-api" 24 hay_traza \
  '{ resource.service.name = "app-web" } && { resource.service.name = "resumen-api" }' "$TMP/traza-apps"
esperar "Tempo: la traza sigue al evento por Kafka (productor y consumidor en la misma traza)" 12 hay_traza \
  '{ resource.service.name = "app-web" && kind = producer } && { resource.service.name = "app-web" && kind = consumer }' \
  "$TMP/traza-kafka"

# ---- Loki
# logs <LogQL> <fichero>: líneas de la última hora (JSON de la API)
logs() {
  curl -sf -G "$LOKI/loki/api/v1/query_range" --data-urlencode "query=$1" --data-urlencode limit=20 \
    --data-urlencode since=1h > "$2" \
    && python3 -c '
import json, sys
flujos = json.load(open(sys.argv[1]))["data"]["result"]
if not any(f["values"] for f in flujos):
    sys.exit("sin líneas")' "$2"
}
esperar "Loki: logs de app-web y resumen-api (Alloy)" 24 logs '{servicio=~"app-web|resumen-api"}' "$TMP/logs.json"
esperar "Loki: logs de app-web con traceId (metadato estructurado)" 12 logs '{servicio="app-web"} | traceId != ""' \
  "$TMP/logs-traza.json"
traza_de_log="$(python3 -c '
import json, sys
for flujo in json.load(open(sys.argv[1]))["data"]["result"]:
    if flujo["stream"].get("traceId"):
        print(flujo["stream"]["traceId"]); break' "$TMP/logs-traza.json" 2>/dev/null)"
traza_en_tempo() { [[ -n "$traza_de_log" && "$(codigo "$TEMPO/api/traces/$traza_de_log")" == 200 ]]; }
esperar "La traza de una línea de log está en Tempo ($traza_de_log)" 12 traza_en_tempo

# ---- Grafana
grafana() { curl -sf -u "admin:${GRAFANA_ADMIN_PASSWORD:-cambia_esto}" "$GRAFANA$1"; }
grafana_lista() { grafana /api/health | grep -q '"database": *"ok"'; }
esperar "Grafana en marcha" 24 grafana_lista
for uid in prometheus loki tempo; do
  origen_sano() { grafana "/api/datasources/uid/$uid/health" | grep -qi '"status": *"OK"'; }
  esperar "Grafana: origen de datos $uid" 6 origen_sano
done
panel() { grafana /api/dashboards/uid/prescripcion-ejercicio | grep -q '"title": *"Prescripción de ejercicio"'; }
esperar "Grafana: panel «Prescripción de ejercicio»" 6 panel

echo
if (( fallos > 0 )); then
  echo "RESUMEN: $fallos comprobaciones de observabilidad fallidas"
  exit 1
fi
echo "RESUMEN: observabilidad correcta"
