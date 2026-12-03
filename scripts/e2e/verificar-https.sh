#!/usr/bin/env bash
# Comprueba el proxy HTTPS (Caddy) delante de app-web, con la pila levantada con el perfil «apps»:
# redirección de HTTP a HTTPS, certificado válido para localhost firmado por la autoridad local de Caddy,
# cookie de sesión Secure, redirecciones con https (cabeceras X-Forwarded-* aplicadas por app-web), login
# completo por HTTPS y ausencia de HSTS en localhost. Con SEGURIDAD_MODO=oidc el login es el de Keycloak,
# también servido por el proxy (https://localhost/auth).
# Uso: ./scripts/e2e/verificar-https.sh [usuario] [clave]     (por defecto medico / medico)
set -uo pipefail
export MSYS_NO_PATHCONV=1

RAIZ="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$RAIZ"
if [[ -f .env ]]; then set -a; source .env; set +a; fi
USUARIO="${1:-medico}"
CLAVE="${2:-medico}"
MODO="${SEGURIDAD_MODO:-bd}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fallos=0

comprobar() {
  local descripcion="$1"; shift
  if "$@"; then echo "[OK]    $descripcion"; else echo "[FALLO] $descripcion"; fallos=$((fallos + 1)); fi
}

# Raíz de la autoridad local de Caddy (la crea al arrancar); con ella curl valida el certificado sin -k
for i in $(seq 1 30); do
  docker compose --profile apps exec -T proxy cat /data/caddy/pki/authorities/local/root.crt > "$TMP/raiz.crt" 2>/dev/null \
    && [[ -s "$TMP/raiz.crt" ]] && curl -s -o /dev/null --cacert "$TMP/raiz.crt" https://localhost/login && break
  sleep 2
done
https() { curl -s --cacert "$TMP/raiz.crt" "$@"; }

# Página que abre la sesión: el formulario de login (bd) o el inicio del login en Keycloak (oidc)
if [[ "$MODO" == "oidc" ]]; then
  ENTRADA=https://localhost/oauth2/authorization/keycloak
else
  ENTRADA=https://localhost/login
fi

redirige_a_https() {
  [[ "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' http://localhost/login)" =~ ^30[178]\ https://localhost/login$ ]]
}
certificado_valido() {
  https -o /dev/null -w '%{ssl_verify_result}' https://localhost/login | grep -qx 0 \
    && openssl x509 -in "$TMP/raiz.crt" -noout -subject | grep -q 'Caddy Local Authority'
}
cookie_secure() {
  https -D "$TMP/cabeceras.txt" -c "$TMP/cookies.txt" -o "$TMP/login.html" "$ENTRADA"
  grep -i '^set-cookie: JSESSIONID=' "$TMP/cabeceras.txt" | grep -qi 'secure' \
    && grep -i '^set-cookie: JSESSIONID=' "$TMP/cabeceras.txt" | grep -qi 'httponly'
}
redireccion_con_https() {
  local esperada=https://localhost/login
  [[ "$MODO" == "oidc" ]] && esperada=https://localhost/oauth2/authorization/keycloak
  [[ "$(https -o /dev/null -w '%{http_code} %{redirect_url}' https://localhost/tasks)" == "302 $esperada" ]]
}
login_por_https() {
  local csrf
  csrf="$(grep -o 'name="_csrf" value="[^"]*"' "$TMP/login.html" | head -1 | sed 's/.*value="//; s/"$//')"
  [[ -n "$csrf" ]] || return 1
  [[ "$(https -b "$TMP/cookies.txt" -c "$TMP/cookies.txt" -o /dev/null -w '%{http_code} %{redirect_url}' \
        --data-urlencode "username=$USUARIO" --data-urlencode "password=$CLAVE" --data-urlencode "_csrf=$csrf" \
        https://localhost/login)" == "302 https://localhost/" ]] \
    && [[ "$(https -b "$TMP/cookies.txt" -o /dev/null -w '%{http_code}' -L https://localhost/)" == "200" ]]
}
login_keycloak_por_https() {
  # Como un navegador: app-web -> formulario de Keycloak (por el proxy) -> credenciales -> vuelta a su área
  local pagina accion final
  pagina="$(https -L -b "$TMP/cookies.txt" -c "$TMP/cookies.txt" -w '\n@@FIN %{http_code} %{url_effective}' \
            https://localhost/tasks)"
  accion="$(grep -o 'id="kc-form-login"[^>]*action="[^"]*"' <<< "$pagina" | sed 's/.*action="//; s/"$//; s/&amp;/\&/g')"
  if [[ "$accion" != https://localhost/auth/* ]]; then
    echo "  (diagnóstico) sin el formulario de Keycloak en https: $(grep -o '@@FIN.*' <<< "$pagina") ·" \
         "título: $(grep -o '<title>[^<]*' <<< "$pagina" | head -1) · acción: ${accion:-ninguna}" >&2
    return 1
  fi
  final="$(https -L -b "$TMP/cookies.txt" -c "$TMP/cookies.txt" -o "$TMP/tras-login.html" \
           -w '%{http_code} %{url_effective}' --data-urlencode "username=$USUARIO" \
           --data-urlencode "password=$CLAVE" --data-urlencode "credentialId=" "$accion")"
  if ! [[ "$final" =~ ^200\ https://localhost/(medico|fisio1|fisio2|admin)$ ]]; then
    echo "  (diagnóstico) tras el login: $final · título: $(grep -o '<title>[^<]*' "$TMP/tras-login.html" | head -1)" \
         "· mensajes: $(grep -o -E 'class="[^"]*(alert|error|mensaje)[^"]*"[^>]*>[^<]{0,160}' "$TMP/tras-login.html" | head -2)" >&2
    return 1
  fi
}
sin_hsts_en_localhost() {
  ! https -D - -o /dev/null https://localhost/login | grep -qi '^strict-transport-security'
}

comprobar "http://localhost redirige a https://localhost" redirige_a_https
comprobar "Certificado válido para localhost, firmado por la autoridad local de Caddy" certificado_valido
comprobar "Cookie de sesión con Secure y HttpOnly" cookie_secure
comprobar "Las redirecciones de app-web usan https (X-Forwarded-Proto aplicado)" redireccion_con_https
if [[ "$MODO" == "oidc" ]]; then
  comprobar "Login de $USUARIO en Keycloak (servido por el proxy) y acceso a su área por HTTPS" login_keycloak_por_https
else
  comprobar "Login de $USUARIO por HTTPS y acceso a su área" login_por_https
fi
comprobar "Sin HSTS en localhost (no afecta a http://localhost:9090)" sin_hsts_en_localhost

if (( fallos > 0 )); then echo "$fallos comprobación(es) del proxy HTTPS fallida(s)."; exit 1; fi
echo "Proxy HTTPS correcto (modo $MODO)."
