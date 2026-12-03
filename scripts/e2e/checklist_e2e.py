"""Checklist E2E del prototipo, de las mejoras 13.1–13.8 y del límite de peticiones contra app-web, resumen-api y KIE Server en marcha.

Requiere que app-web envíe el correo al sumidero SMTP local (scripts/e2e/smtp_sumidero.py), es decir,
MAIL_HOST=127.0.0.1 y MAIL_PORT=2525 en el entorno de app-web, y la misma RESUMEN_API_KEY que las apps.
Con SEGURIDAD_MODO=oidc los usuarios inician sesión en Keycloak y las tareas de cada uno se consultan en KIE
Server con su token (KIE_CLIENT_SECRET; E2E_CA con la raíz del proxy si Keycloak se sirve por https).
Uso: python scripts/e2e/checklist_e2e.py <fichero-de-correos-del-sumidero>
"""
import base64
import datetime
import email
import http.cookiejar
import json
import os
import re
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

APP = "http://localhost:9090"
RESUMEN_API = "http://localhost:9091"
KIE = "http://localhost:8080/kie-server/services/rest/server"
CONTENEDOR = "exercise-prescription_1.0.0-SNAPSHOT"
PROCESO = "exercise-prescription.PrescripcionEjercicio"
CORREOS = sys.argv[1]
CLAVE_API = os.environ.get("RESUMEN_API_KEY", "")
OIDC = os.environ.get("SEGURIDAD_MODO", "bd") == "oidc"
# Keycloak publicado en este equipo (el emisor de los tokens es siempre su URL pública)
KEYCLOAK_URL_LOCAL = os.environ.get("KEYCLOAK_URL_LOCAL", "http://localhost:8180/auth")
KEYCLOAK_REALM = os.environ.get("KEYCLOAK_REALM", "prescripcion")
CLAVE_WBADMIN = os.environ.get("KIE_PASSWORD", "wbadmin")
KIE_CLIENT_SECRET = os.environ.get("KIE_CLIENT_SECRET", "")
CONTEXTO_TLS = ssl.create_default_context(cafile=os.environ["E2E_CA"]) if os.environ.get("E2E_CA") else None
resultados = []


def comprobar(descripcion, condicion, detalle=""):
    resultados.append((bool(condicion), descripcion, detalle))
    print(("[OK]    " if condicion else "[FALLO] ") + descripcion + (" -> " + detalle if detalle and not condicion else ""),
          flush=True)
    return condicion


class SinRedireccion(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class PoliticaNavegador(http.cookiejar.DefaultCookiePolicy):
    """Como los navegadores, envía las cookies Secure (las de Keycloak) también a http://localhost."""
    def return_ok_secure(self, cookie, request):
        return (not cookie.secure or request.type == "https"
                or urllib.parse.urlsplit(request.get_full_url()).hostname in ("localhost", "127.0.0.1"))


class Sesion:
    def __init__(self, usuario=None, clave=None):
        manejadores = [urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar(PoliticaNavegador())),
                       SinRedireccion()]
        if CONTEXTO_TLS:
            manejadores.append(urllib.request.HTTPSHandler(context=CONTEXTO_TLS))
        self.opener = urllib.request.build_opener(*manejadores)
        if usuario and OIDC:
            assert self.login_keycloak(usuario, clave), "login de " + usuario + " en Keycloak"
        elif usuario:
            estado, cab, _ = self.post("/login", {"username": usuario, "password": clave})
            assert estado == 302 and not cab.get("Location", "").endswith("error"), "login de " + usuario

    def seguir(self, metodo, ruta, datos=None):
        """Sigue las redirecciones (app-web y Keycloak); devuelve (estado, url final, html)."""
        url = ruta if ruta.startswith("http") else APP + ruta
        estado, cab, html = self.pedir(metodo, url, datos)
        for _ in range(10):
            if estado not in (301, 302, 303, 307, 308) or not cab.get("Location"):
                break
            url = urllib.parse.urljoin(url, cab["Location"])
            estado, cab, html = self.pedir("GET", url)
        return estado, url, html

    def login_keycloak(self, usuario, clave):
        """Flujo de un navegador: app-web -> página de login de Keycloak -> credenciales -> vuelta a app-web."""
        _, _, html = self.seguir("GET", "/tasks")
        accion = re.search(r'<form[^>]+id="kc-form-login"[^>]+action="([^"]+)"', html)
        if not accion:
            return False
        _, url, _ = self.seguir("POST", accion.group(1).replace("&amp;", "&"),
                                {"username": usuario, "password": clave, "credentialId": ""})
        return url.startswith(APP)

    def pedir(self, metodo, ruta, datos=None):
        cuerpo = urllib.parse.urlencode(datos, doseq=True).encode("utf-8") if datos is not None else None
        url = ruta if ruta.startswith("http") else APP + ruta
        peticion = urllib.request.Request(url, data=cuerpo, method=metodo)
        if cuerpo is not None:
            peticion.add_header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        try:
            with self.opener.open(peticion, timeout=60) as r:
                return r.status, dict(r.headers), r.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            return e.code, dict(e.headers), e.read().decode("utf-8", "replace")

    def get(self, ruta):
        return self.pedir("GET", ruta)

    def csrf(self):
        """Token CSRF de la sesión (mejora 13.2): del formulario de login o, en modo oidc (sin formulario), del
        de cierre de sesión del listado de tareas."""
        for ruta in ("/login", "/tasks"):
            _, _, html = self.get(ruta)
            m = re.search(r'name="_csrf"\s+value="([^"]+)"', html)
            if m:
                return m.group(1)
        return ""

    def post(self, ruta, datos):
        datos = dict(datos)
        datos.setdefault("_csrf", self.csrf())
        return self.pedir("POST", ruta, datos)

    def post_sin_csrf(self, ruta, datos):
        return self.pedir("POST", ruta, datos)

    def post_archivo(self, ruta, campo, nombre, contenido, tipo):
        """POST multipart/form-data con un archivo (y el token CSRF como campo, igual que el navegador)."""
        frontera = "----e2e" + base64.b16encode(os.urandom(8)).decode()
        partes = [("--%s" % frontera).encode(),
                  b'Content-Disposition: form-data; name="_csrf"', b"", self.csrf().encode(),
                  ("--%s" % frontera).encode(),
                  ('Content-Disposition: form-data; name="%s"; filename="%s"' % (campo, nombre)).encode(),
                  ("Content-Type: %s" % tipo).encode(), b"", contenido, ("--%s--" % frontera).encode(), b""]
        peticion = urllib.request.Request(APP + ruta, data=b"\r\n".join(partes), method="POST")
        peticion.add_header("Content-Type", "multipart/form-data; boundary=" + frontera)
        try:
            with self.opener.open(peticion, timeout=60) as r:
                return r.status, dict(r.headers), r.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            return e.code, dict(e.headers), e.read().decode("utf-8", "replace")


def kie(metodo, ruta, cuerpo=None):
    peticion = urllib.request.Request(KIE + ruta, data=json.dumps(cuerpo).encode() if cuerpo is not None else None,
                                      method=metodo)
    # Modo bd: básica de wbadmin; modo oidc: KIE Server solo acepta tokens
    peticion.add_header("Authorization", "Bearer " + token_kie("wbadmin") if OIDC
                        else "Basic " + base64.b64encode(("wbadmin:" + CLAVE_WBADMIN).encode()).decode())
    peticion.add_header("Accept", "application/json")
    peticion.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(peticion, timeout=60) as r:
        texto = r.read().decode("utf-8")
        return json.loads(texto) if texto else None


_tokens = {}


def token_kie(usuario):
    """Token de Keycloak del usuario (cliente kie-server) para llamar a KIE Server en modo oidc."""
    if usuario not in _tokens:
        datos = urllib.parse.urlencode({"grant_type": "password", "client_id": "kie-server",
                                        "client_secret": KIE_CLIENT_SECRET, "username": usuario,
                                        "password": CLAVE_WBADMIN if usuario == "wbadmin" else usuario}).encode()
        peticion = urllib.request.Request(
            KEYCLOAK_URL_LOCAL + "/realms/%s/protocol/openid-connect/token" % KEYCLOAK_REALM, data=datos)
        with urllib.request.urlopen(peticion, timeout=60) as r:
            _tokens[usuario] = json.load(r)["access_token"]
    return _tokens[usuario]


def tareas_kie(usuario, pid):
    """Tareas de la instancia que KIE Server muestra al usuario: en modo bd, wbadmin con ?user=; en modo oidc, con el
    token del propio usuario (KIE Server ya no admite ?user=)."""
    ruta = "/queries/tasks/instances/pot-owners?page=0&pageSize=200"
    if OIDC:
        peticion = urllib.request.Request(KIE + ruta, headers={"Accept": "application/json",
                                                              "Authorization": "Bearer " + token_kie(usuario)})
        with urllib.request.urlopen(peticion, timeout=60) as r:
            datos = json.load(r)
    else:
        datos = kie("GET", ruta + "&user=" + usuario)
    return [t for t in datos.get("task-summary", []) if t["task-proc-inst-id"] == pid]


def estado_instancia(pid):
    return kie("GET", "/containers/%s/processes/instances/%d" % (CONTENEDOR, pid))["process-instance-state"]


def enlaces(html, perfil):
    """(id de tarea, texto de la fila) de cada tarea del listado."""
    filas = re.findall(r'<li>(.*?)</li>', html, re.S)
    salida = []
    for fila in filas:
        m = re.search(r'href="/%s/tasks/(\d+)"' % perfil, fila)
        if m:
            salida.append((int(m.group(1)), re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", fila))))
    return salida


def tarea_de(sesion, perfil, nombre, pid):
    _, _, html = sesion.get("/tasks")
    for tid, texto in enlaces(html, perfil):
        if nombre in texto and ("Instancia %d " % pid) in texto:
            return tid
    return None


def resumen_api(ruta, con_clave=True):
    peticion = urllib.request.Request(RESUMEN_API + ruta)
    if con_clave and CLAVE_API:
        peticion.add_header("X-API-Key", CLAVE_API)
    try:
        with urllib.request.urlopen(peticion, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, None


def leer_mensajes():
    """Correos capturados por el sumidero (los de cita con fecha son MIME con el archivo de calendario)."""
    try:
        bruto = open(CORREOS, encoding="utf-8").read()
    except FileNotFoundError:
        return []
    return [email.message_from_string(trozo) for trozo in bruto.split("=====FIN=====\n") if trozo.strip()]


def leer_correos():
    """Texto decodificado (quoted-printable o base64, UTF-8) de cada correo."""
    cuerpos = []
    for mensaje in leer_mensajes():
        partes = [p for p in mensaje.walk() if p.get_content_type() == "text/plain" and not p.get_filename()]
        cuerpos.append("".join(p.get_payload(decode=True).decode("utf-8") for p in partes))
    return cuerpos


def leer_calendarios():
    """Contenido de los archivos de calendario (cita.ics) adjuntos."""
    return [p.get_payload(decode=True).decode("utf-8") for m in leer_mensajes() for p in m.walk()
            if p.get_filename() == "cita.ics"]


def calendario_de(pid, secuencia, segundos=30):
    limite = time.time() + segundos
    while time.time() < limite:
        for ics in leer_calendarios():
            if ("UID:cita-%d@" % pid) in ics and ("SEQUENCE:%d" % secuencia) in ics:
                return ics
        time.sleep(1)
    return ""


def esperar_correo(token_previo=None, segundos=40):
    """Último correo de cita (con enlaces de respuesta) cuyo token es distinto del anterior."""
    limite = time.time() + segundos
    while time.time() < limite:
        for cuerpo in reversed(leer_correos()):
            tokens = re.findall(r"respuesta/confirmar\?token=([0-9a-f-]{36})", cuerpo)
            if tokens:
                if tokens[-1] != token_previo:
                    return tokens[-1], cuerpo
                break
        time.sleep(1)
    return None, ""


def esperar_correo_resumen(token_resumen, segundos=40):
    limite = time.time() + segundos
    while time.time() < limite:
        for cuerpo in leer_correos():
            if "/entrenamiento/resumen/" + token_resumen in cuerpo:
                return cuerpo
        time.sleep(1)
    return ""


DATOS_MEDICA = {
    "nombre": "Lucía", "apellidos": "Martínez García", "edad": "45", "email": "paciente@example.com",
    "patologias": "Dolor lumbar recurrente", "peso": "72.5", "altura": "168", "tensionArterial": "120/80",
    "frecuenciaCardiacaReposo": "68", "medicacionActual": "Sin medicación habitual", "nivelActividad": "MODERADO",
    "riesgoCardiovascular": "BAJO", "dolorActual": "4", "zonaDolor": "Zona lumbar",
    "contraindicaciones": "Evitar cargas elevadas", "objetivoPrincipal": "FUERZA",
    "necesitaRevisionFisio": "true", "_necesitaRevisionFisio": "on",
    "fechaCitaFisio": (datetime.date.today() + datetime.timedelta(days=10)).isoformat() + "T09:30"}
DATOS_FISICA = {"dolorEscala": "4", "limitacionFuncional": "Molestia al flexionar el tronco",
                "rangoMovimiento": "Flexión lumbar ligeramente limitada", "observacionesPostura": "Ligera hiperlordosis",
                "nivelMovilidad": "MEDIO", "equilibrio": "MEDIO", "fuerzaGeneral": "BAJO",
                "recomendacionesFisio": "Movilidad y fortalecimiento progresivo", "comentarioFisioterapeuta": "Colaboradora"}
DATOS_PRESCRIPCION = {"duracionSemanas": "8", "frecuenciaSemanal": "3",
                      "objetivoPrincipal": "Mejorar la movilidad lumbar y la fuerza", "tipoTrabajo": "Movilidad y fuerza",
                      "restricciones": "Sin impactos", "observaciones": "Revisar a las 4 semanas"}


def seguimiento_fisio(sesion, pid, requiere_medico, cambia):
    tid = tarea_de(sesion, "fisio1", "Seguimiento fisioterapéutico", pid)
    sesion.get("/fisio1/tasks/%d" % tid)
    datos = {"dolorActual": "2", "adherencia": "85", "evolucion": "Mejora progresiva", "incidencias": "Ninguna",
             "observaciones": "Sin cambios", "_requiereSeguimientoMedico": "on", "_cambiaPrescripcion": "on"}
    if requiere_medico:
        datos["requiereSeguimientoMedico"] = "true"
    if cambia:
        datos["cambiaPrescripcion"] = "true"
    estado, cab, _ = sesion.post("/fisio1/tasks/%d/seguimiento-fisio" % tid, datos)
    return tid, estado, cab.get("Location", "")


def seguimiento_medico(sesion, pid, continuar, cambia):
    tid = tarea_de(sesion, "medico", "Seguimiento médico", pid)
    _, _, html = sesion.get("/medico/tasks/%d" % tid)
    datos = {"evolucionClinica": "Evolución favorable", "nuevasContraindicaciones": "Ninguna",
             "observaciones": "Revisado", "_necesitaContinuar": "on", "_cambiaPrescripcion": "on"}
    if continuar:
        datos["necesitaContinuar"] = "true"
    if cambia:
        datos["cambiaPrescripcion"] = "true"
    estado, _, _ = sesion.post("/medico/tasks/%d/seguimiento-medico" % tid, datos)
    return html, estado


def prescripcion_diseno_publicacion(fisio1, fisio2, pid, semanas="8"):
    tid = tarea_de(fisio1, "fisio1", "Prescripción física", pid)
    _, _, html_presc = fisio1.get("/fisio1/tasks/%d" % tid)
    datos = dict(DATOS_PRESCRIPCION, duracionSemanas=semanas)
    fisio1.post("/fisio1/tasks/%d/prescripcion" % tid, datos)
    tid = tarea_de(fisio2, "fisio2", "Diseño de entrenamiento", pid)
    _, _, html_diseno = fisio2.get("/fisio2/tasks/%d" % tid)
    ids = dict((n, i) for i, n in re.findall(r'name="ejercicioIds"[^>]*?value="(\d+)"[^>]*?data-nombre="([^"]+)"', html_diseno))
    elegidos = [ids[n] for n in ("Movilidad de cadera", "Puente de glúteo", "Caminata suave") if n in ids]
    fisio2.post("/fisio2/tasks/%d/entrenamiento" % tid,
                {"nombrePlan": "Plan inicial de movilidad y fuerza lumbar",
                 "indicacionesGenerales": "Calentar 5 minutos. Realizar los ejercicios sin dolor.",
                 "observacionesEntrenador": "Progresar según tolerancia", "ejercicioIds": elegidos})
    tid = tarea_de(fisio2, "fisio2", "Subir entrenamiento", pid)
    _, _, html_subir = fisio2.get("/fisio2/tasks/%d" % tid)
    estado, cab, _ = fisio2.post("/fisio2/tasks/%d/subir-entrenamiento" % tid, {})
    return html_presc, html_diseno, html_subir, ids, estado, cab.get("Location", "")


def id_ejercicio_admin(admin, nombre):
    _, _, html = admin.get("/admin/catalogo")
    m = re.search(r'id="ejercicio-(\d+)">\s*<h2>' + re.escape(nombre) + r'(?: \(inactivo\))?</h2>', html)
    return int(m.group(1)) if m else None


def main():
    anonimo = Sesion()
    # 7. Seguridad: anónimo -> login
    estado, cab, _ = anonimo.get("/tasks")
    entrada = "/oauth2/authorization/keycloak" if OIDC else "/login"
    comprobar("Anónimo en /tasks redirige a " + entrada, estado == 302 and cab.get("Location", "").endswith(entrada))

    medico = Sesion("medico", "medico")
    fisio1 = Sesion("fisio1", "fisio1")
    fisio2 = Sesion("fisio2", "fisio2")
    admin = Sesion("admin", "admin")
    for sesion, area in ((medico, "/medico"), (fisio1, "/fisio1"), (fisio2, "/fisio2"), (admin, "/admin")):
        estado, cab, _ = sesion.get("/")
        comprobar(("Login en Keycloak" if OIDC else "Login correcto (usuarios en PostgreSQL)") + " y aterrizaje en "
                  + area,
                  estado == 302 and cab.get("Location", "").endswith(area))

    # 13.2 CSRF: un POST sin token se rechaza
    estado, _, _ = medico.post_sin_csrf("/start", {})
    comprobar("13.2 POST /start sin token CSRF -> 403", estado == 403)

    # 1. medico inicia y completa la evaluación con revisión
    estado, cab, _ = medico.post("/start", {})
    comprobar("POST /start redirige a /tasks", estado == 302 and cab.get("Location", "").endswith("/tasks"))
    _, _, html = medico.get("/tasks")
    nuevas = [(tid, txt) for tid, txt in enlaces(html, "medico") if "Nuevo paciente" in txt]
    comprobar("El médico ve su tarea «Evaluación médica» (Nuevo paciente)", nuevas, html[:300])
    tid_medica, texto = max(nuevas)
    pid = int(re.search(r"Instancia (\d+)", texto).group(1))
    estado, _, html = medico.get("/medico/tasks/%d" % tid_medica)
    comprobar("Formulario de evaluación médica abierto (claim + start)", estado == 200 and "Completar evaluación médica" in html)
    estado, cab, _ = medico.post("/medico/tasks/%d/evaluacion-medica" % tid_medica, DATOS_MEDICA)
    comprobar("Evaluación médica completada", estado == 302 and cab.get("Location", "").endswith("/tasks"))

    variables = kie("GET", "/containers/%s/processes/instances/%d/variables" % (CONTENEDOR, pid))
    comprobar("KIE guarda evaluacionMedica como variable de proceso", "evaluacionMedica" in variables, str(variables)[:300])

    # 2. Antes de confirmar: evaluación física invisible e inaccesible
    fisicas = tareas_kie("fisio1", pid)
    comprobar("KIE ha creado la tarea «Evaluación física» para fisio1", fisicas, str(fisicas))
    tid_fisica = fisicas[0]["task-id"]
    _, _, html = fisio1.get("/tasks")
    comprobar("Sin confirmar: fisio1 no ve la evaluación física", "/fisio1/tasks/%d\"" % tid_fisica not in html)
    estado, cab, _ = fisio1.get("/fisio1/tasks/%d" % tid_fisica)
    comprobar("Sin confirmar: acceso directo a la URL bloqueado", estado == 302 and cab.get("Location", "").endswith("/tasks"))
    estado, _, _ = medico.get("/medico/tasks/%d" % tid_fisica)
    comprobar("13.1 medico con su prefijo no abre una tarea de fisio1 -> 403", estado == 403)

    # 3. Correo con los enlaces; el paciente pide otra fecha (13.4: subproceso de reprogramación)
    token_inicial, correo = esperar_correo()
    comprobar("Correo de cita recibido por SMTP (vía Kafka) con los dos enlaces",
              token_inicial and "respuesta/nueva-cita?token=" + token_inicial in correo
              and "Hola Lucía Martínez García" in correo, correo[-400:])
    ics = calendario_de(pid, 0)
    comprobar("11 La invitación lleva la fecha y el archivo de calendario (cita.ics)",
              "BEGIN:VEVENT" in ics and "DTSTART:" in ics and "a las 09:30" in correo, ics[:200])
    estado, _, html = anonimo.get("/respuesta/nueva-cita?token=" + token_inicial)
    comprobar("13.4 El paciente solicita una nueva cita sin login",
              estado == 200 and "Recibirás un correo con una nueva propuesta de fecha" in html)
    reprogramar = []
    for _ in range(20):
        reprogramar = [t for t in tareas_kie("fisio1", pid) if t["task-name"] == "Reprogramar cita"]
        if reprogramar:
            break
        time.sleep(1)
    comprobar("13.4 La señal SolicitudNuevaCita crea en KIE la tarea «Reprogramar cita» (fisio1)", reprogramar)
    tid_reprogramar = tarea_de(fisio1, "fisio1", "Reprogramar cita", pid)
    comprobar("13.4 fisio1 ve la reprogramación en su listado", tid_reprogramar == reprogramar[0]["task-id"] if reprogramar else False)
    estado, _, html = fisio1.get("/fisio1/tasks/%d" % tid_reprogramar)
    comprobar("13.4 El formulario muestra la solicitud del paciente",
              estado == 200 and "El paciente pide otra fecha" in html and 'type="datetime-local"' in html)
    fecha = (datetime.date.today() + datetime.timedelta(days=7)).isoformat() + "T10:30"
    estado, cab, _ = fisio1.post("/fisio1/tasks/%d/reprogramar-cita" % tid_reprogramar,
                                 {"fechaCita": fecha, "observaciones": "Acudir con ropa cómoda"})
    comprobar("13.4 Nueva propuesta enviada (tarea completada)", estado == 302 and cab.get("Location", "").endswith("/tasks"))
    variables = kie("GET", "/containers/%s/processes/instances/%d/variables" % (CONTENEDOR, pid))
    comprobar("13.4 KIE guarda reprogramacionCita con la nueva fecha", fecha in str(variables.get("reprogramacionCita")),
              str(variables.get("reprogramacionCita"))[:200])
    token, correo = esperar_correo(token_inicial)
    dia = datetime.date.fromisoformat(fecha[:10]).strftime("%d/%m/%Y")
    comprobar("13.4 Correo con la nueva propuesta (fecha, hora y observaciones)",
              token and ("el %s a las 10:30" % dia) in correo and "Acudir con ropa cómoda" in correo, correo[-500:])
    comprobar("11 La nueva propuesta sustituye a la anterior en el calendario (mismo UID, SEQUENCE 1)",
              calendario_de(pid, 1) != "")
    estado, _, html = anonimo.get("/respuesta/confirmar?token=" + token_inicial)
    comprobar("13.4 El enlace anterior queda sustituido -> 410", estado == 410 and "Enlace sustituido" in html)
    _, _, html = fisio1.get("/tasks")
    comprobar("13.4 Hasta confirmar la nueva cita la evaluación física sigue oculta", "/fisio1/tasks/%d\"" % tid_fisica not in html)
    estado, _, html = anonimo.get("/respuesta/confirmar?token=" + token)
    comprobar("El paciente confirma la cita sin login", estado == 200 and "Cita confirmada" in html)
    estado, cab, cuerpo = anonimo.get("/respuesta/cita.ics?token=" + token)
    comprobar("11 Tras confirmar, el paciente descarga la cita para su calendario",
              "/respuesta/cita.ics?token=" in html and estado == 200
              and "text/calendar" in cab.get("Content-Type", "") and ("UID:cita-%d@" % pid) in cuerpo)
    estado, _, _ = anonimo.get("/respuesta/confirmar?token=00000000-0000-0000-0000-000000000000")
    comprobar("Token de respuesta no válido -> 404", estado == 404)
    _, _, html = fisio1.get("/tasks")
    comprobar("Tras confirmar: fisio1 ve la evaluación física", "/fisio1/tasks/%d\"" % tid_fisica in html)

    # 4. Evaluación física -> prescripción -> diseño -> publicación
    estado, _, html = fisio1.get("/fisio1/tasks/%d" % tid_fisica)
    comprobar("Evaluación física muestra los datos del médico", estado == 200 and "Dolor lumbar recurrente" in html and "120/80" in html)
    fisio1.post("/fisio1/tasks/%d/evaluacion-fisica" % tid_fisica, DATOS_FISICA)
    html_presc, html_diseno, html_subir, catalogo, estado, ubicacion = prescripcion_diseno_publicacion(fisio1, fisio2, pid)
    comprobar("Prescripción muestra evaluación médica y física", "Molestia al flexionar el tronco" in html_presc and "Lucía" in html_presc)
    comprobar("Diseño muestra los 8 ejercicios activos del catálogo", len(catalogo) == 8, str(catalogo))
    comprobar("Diseño muestra la prescripción (8 semanas, 3 días por semana)", "8 semanas" in html_diseno and "3 días por semana" in html_diseno)
    comprobar("Subir entrenamiento muestra el plan y los ejercicios", "<li>Puente de glúteo</li>" in html_subir and "Plan inicial" in html_subir)
    token_resumen = ubicacion.rsplit("/", 1)[-1]
    comprobar("Publicar redirige a /entrenamiento/resumen/{token}", estado == 302 and "/entrenamiento/resumen/" in ubicacion, ubicacion)
    _, _, html = fisio2.get(ubicacion)
    comprobar("13.6 Aviso de publicación con el envío del enlace al paciente", "Se ha enviado al paciente el enlace" in html)
    estado, _, html = anonimo.get("/entrenamiento/resumen/" + token_resumen)
    comprobar("Resumen visible sin login con todos los bloques",
              estado == 200 and all(t in html for t in ("Paciente", "Entrenamiento asignado", "8 semanas", "3 días por semana",
                                                       "Indicaciones generales", "<li>Caminata suave</li>",
                                                       "Observaciones del entrenador", "window.print()", token_resumen)))
    estado, cab, cuerpo = anonimo.get("/entrenamiento/resumen/%s/pdf" % token_resumen)
    comprobar("13.7 PDF del resumen generado en el servidor",
              estado == 200 and cab.get("Content-Type", "").startswith("application/pdf") and cuerpo.startswith("%PDF-"),
              cab.get("Content-Type", ""))
    estado, _, _ = anonimo.get("/entrenamiento/resumen/no-existe")
    comprobar("Resumen con token inexistente -> 404", estado == 404)
    estado, api = resumen_api("/api/resumenes/" + token_resumen)
    comprobar("resumen-api guarda el resumen (GET 200, versión 1)",
              estado == 200 and api["processInstanceId"] == pid and api["duracionSemanas"] == 8 and api["version"] == 1, str(api)[:200])
    estado, _ = resumen_api("/api/resumenes/" + token_resumen, con_clave=False)
    comprobar("13.2 resumen-api sin X-API-Key -> 401", estado == 401 or not CLAVE_API)
    correo = esperar_correo_resumen(token_resumen)
    comprobar("13.6 Correo al paciente con el enlace al resumen (vía Kafka y SMTP)",
              "Tu fisioterapeuta ha publicado tu plan de entrenamiento" in correo, correo[-300:])

    # 13. El paciente registra una sesión desde su enlace (sin login; el token CSRF va en la propia página)
    _, _, html = anonimo.get("/entrenamiento/resumen/" + token_resumen)
    csrf_resumen = re.search(r'name="_csrf"\s+value="([^"]+)"', html)
    estado, _, _ = anonimo.post("/entrenamiento/resumen/%s/sesiones" % token_resumen,
                                {"_csrf": csrf_resumen.group(1) if csrf_resumen else "",
                                 "fecha": datetime.date.today().isoformat(), "dolor": "3", "esfuerzo": "6",
                                 "comentario": "Sin molestias"})
    _, _, html = anonimo.get("/entrenamiento/resumen/" + token_resumen)
    comprobar("13 El paciente registra una sesión desde su resumen y ve su progreso",
              estado == 302 and "Has registrado 1 sesión" in html and "dolor 3/10, esfuerzo 6/10" in html)
    tid = tarea_de(fisio1, "fisio1", "Seguimiento fisioterapéutico", pid)
    _, _, html = fisio1.get("/fisio1/tasks/%d" % (tid or 0))
    comprobar("13 El seguimiento muestra la adherencia registrada por el paciente",
              "Adherencia registrada por el paciente" in html and "1 registrada (" in html and "Sin molestias" in html)

    # 5. Seguimiento fisio sin médico y sin cambio -> nuevo seguimiento; con cambio -> nueva prescripción
    tid_seg, estado, _ = seguimiento_fisio(fisio1, pid, False, False)
    nuevo = tarea_de(fisio1, "fisio1", "Seguimiento fisioterapéutico", pid)
    comprobar("Seguimiento sin médico ni cambio -> nuevo seguimiento fisioterapéutico", nuevo and nuevo != tid_seg)
    seguimiento_fisio(fisio1, pid, False, True)
    comprobar("Seguimiento con cambio -> nueva prescripción física (sin repetir la evaluación física)",
              tarea_de(fisio1, "fisio1", "Prescripción física", pid) and not tareas_kie("fisio1", pid)[0]["task-name"].startswith("Evaluación"))
    # 13.7 Catálogo: el administrador retira temporalmente un ejercicio
    id_bici = id_ejercicio_admin(admin, "Bicicleta estática")
    estado, _, _ = admin.post("/admin/catalogo/ejercicios/%d/activo" % id_bici, {"activo": "false"})
    comprobar("13.7 El administrador desactiva «Bicicleta estática»", estado == 302 and id_bici)
    html_presc, _, _, catalogo, estado, ubicacion_v2 = prescripcion_diseno_publicacion(fisio1, fisio2, pid, semanas="10")
    comprobar("13.7 El diseño ya no ofrece el ejercicio desactivado", len(catalogo) == 7 and "Bicicleta estática" not in catalogo,
              str(sorted(catalogo)))
    admin.post("/admin/catalogo/ejercicios/%d/activo" % id_bici, {"activo": "true"})
    comprobar("13.7 Reactivado: vuelve a estar en el catálogo activo", id_ejercicio_admin(admin, "Bicicleta estática") == id_bici)
    comprobar("La nueva prescripción parte de la vigente", 'value="8"' in html_presc)

    # 12. Imagen y vídeo del ejercicio: el administrador los añade y el paciente los ve en su resumen
    png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
    id_puente = id_ejercicio_admin(admin, "Puente de glúteo")
    estado, _, _ = admin.post_archivo("/admin/catalogo/ejercicios/%d/imagen" % id_puente, "imagen", "puente.png",
                                      png, "image/png")
    admin.post("/admin/catalogo/ejercicios/%d/video" % id_puente, {"videoUrl": "https://videos.example.com/puente"})
    _, _, html = anonimo.get("/entrenamiento/resumen/" + token_resumen)
    ruta_imagen = re.search(r'src="(/catalogo/ejercicios/%d/imagen\?v=\d+)"' % id_puente, html)
    comprobar("12 El administrador sube la imagen y el vídeo; el resumen del paciente los muestra",
              estado == 302 and ruta_imagen is not None and "https://videos.example.com/puente" in html
              and "<li>Caminata suave</li>" in html)
    estado, cab, _ = anonimo.get(ruta_imagen.group(1) if ruta_imagen else "/catalogo/ejercicios/0/imagen")
    comprobar("12 La imagen se sirve sin login con su tipo y caché",
              estado == 200 and cab.get("Content-Type") == "image/png" and "max-age" in cab.get("Cache-Control", ""))
    token_v2 = ubicacion_v2.rsplit("/", 1)[-1]
    _, _, html = anonimo.get("/entrenamiento/resumen/" + token_resumen)
    comprobar("13.7 La versión 1 avisa de la versión 2 y enlaza a ella",
              "Existe una versión más reciente de este plan (versión 2)." in html and "/entrenamiento/resumen/" + token_v2 in html)
    estado, api = resumen_api("/api/resumenes/" + token_v2)
    comprobar("13.7 resumen-api numera la nueva publicación como versión 2", estado == 200 and api["version"] == 2 and api["duracionSemanas"] == 10)
    comprobar("Tras republicar vuelve el seguimiento fisioterapéutico", tarea_de(fisio1, "fisio1", "Seguimiento fisioterapéutico", pid))

    # 6. Seguimiento fisio con médico -> seguimiento médico (continuar sin cambio, continuar con cambio, finalizar)
    seguimiento_fisio(fisio1, pid, True, True)
    html, estado = seguimiento_medico(medico, pid, True, False)
    comprobar("Seguimiento médico muestra el seguimiento del fisioterapeuta", "Mejora progresiva" in html and "85 %" in html)
    comprobar("Médico continúa sin cambio -> seguimiento fisioterapéutico", tarea_de(fisio1, "fisio1", "Seguimiento fisioterapéutico", pid))
    seguimiento_fisio(fisio1, pid, True, False)
    seguimiento_medico(medico, pid, True, True)
    comprobar("Médico continúa con cambio -> prescripción física", tarea_de(fisio1, "fisio1", "Prescripción física", pid))
    prescripcion_diseno_publicacion(fisio1, fisio2, pid)
    seguimiento_fisio(fisio1, pid, True, False)
    seguimiento_medico(medico, pid, False, True)
    comprobar("Médico no continúa -> el proceso finaliza (estado 2)", estado_instancia(pid) == 2)

    # 1 (b). Evaluación sin revisión -> fin inmediato y sin notificación
    medico.post("/start", {})
    _, _, html = medico.get("/tasks")
    tid_b, texto = max((t for t in enlaces(html, "medico") if "Nuevo paciente" in t[1]))
    pid_b = int(re.search(r"Instancia (\d+)", texto).group(1))
    medico.get("/medico/tasks/%d" % tid_b)
    datos = dict(DATOS_MEDICA)
    datos.pop("necesitaRevisionFisio")
    medico.post("/medico/tasks/%d/evaluacion-medica" % tid_b, datos)
    comprobar("Evaluación sin revisión -> el proceso termina", estado_instancia(pid_b) == 2)

    # 7. Seguridad entre áreas y tareas
    estado, _, _ = medico.get("/fisio1")
    comprobar("medico en /fisio1 -> 403", estado == 403)
    estado, _, _ = medico.get("/fisio1/tasks/%d" % tid_fisica)
    comprobar("medico en /fisio1/tasks/{id} -> 403", estado == 403)
    estado, _, _ = fisio1.post("/fisio1/tasks/%d/evaluacion-medica" % tid_b, DATOS_MEDICA)
    comprobar("fisio1 en el POST de evaluación médica -> 403", estado == 403)

    # 8. admin accede a todas las áreas y tareas
    for area in ("/medico", "/fisio1", "/fisio2", "/admin", "/admin/usuarios", "/admin/catalogo", "/admin/auditoria",
                 "/admin/privacidad"):
        estado, _, _ = admin.get(area)
        comprobar("admin accede a " + area, estado == 200)
    admin.post("/start", {})
    _, _, html = admin.get("/tasks")
    tareas_admin = enlaces(html, "admin")
    comprobar("admin ve las tareas en su listado (8 categorías)", tareas_admin and html.count("<h2>") >= 8)
    tid_admin = max(t for t, _ in tareas_admin)
    estado, _, _ = fisio1.get("/fisio1/tasks/%d" % tid_admin)
    comprobar("13.1 fisio1 con su prefijo no abre una evaluación médica pendiente -> 403", estado == 403)
    estado, _, html = admin.get("/admin/tasks/%d" % tid_admin)
    comprobar("admin abre una tarea", estado == 200 and "Completar evaluación médica" in html)

    # RGPD: derechos del paciente (su proceso principal ya terminó)
    estado, _, html = admin.post("/admin/privacidad/consulta", {"email": " Paciente@Example.com "})
    comprobar("RGPD El administrador encuentra por email sus notificaciones, resúmenes y procesos",
              estado == 200 and "Proceso %d" % pid in html and "Plan inicial de movilidad" in html, str(estado))
    estado, cab, cuerpo = admin.post("/admin/privacidad/exportacion", {"email": "paciente@example.com"})
    try:
        exportado = json.loads(cuerpo)
    except ValueError:
        exportado = {}
    procesos = {p["id"]: p["estado"] for p in exportado.get("procesos", [])}
    comprobar("RGPD Descarga de sus datos en JSON, sin los tokens de los enlaces",
              estado == 200 and "attachment" in cab.get("Content-Disposition", "")
              and bool(exportado.get("notificaciones")) and bool(exportado.get("resumenes"))
              and procesos.get(pid) == "Completado" and "token" not in cuerpo.lower(), str(procesos)[:300])
    accesos = [a for a in exportado.get("accesos", []) if a.get("processInstanceId") == pid]
    comprobar("RGPD Registro de accesos del paciente: quién abrió sus tareas y consultó su resumen",
              "Accesos a sus datos" in html and any(a["accion"] == "TAREA_ABIERTA" and a["usuario"] == "fisio1"
                                                    for a in accesos)
              and any(a["accion"] == "RESUMEN_CONSULTADO" for a in accesos), str(len(accesos)))
    en_curso = sorted(i for i, e in procesos.items() if e == "En curso")   # de ejecuciones anteriores sin terminar
    admin.post("/admin/privacidad/supresion", {"email": "paciente@example.com", "confirmacion": "true"})
    _, _, aviso = admin.get("/admin/privacidad")
    if en_curso:
        comprobar("RGPD Con procesos en curso %s la supresión se rechaza" % en_curso, "procesos en curso" in aviso)
    else:
        _, _, despues = admin.post("/admin/privacidad/consulta", {"email": "paciente@example.com"})
        comprobar("RGPD Supresión: se borran sus notificaciones y resúmenes publicados",
                  "Datos de contacto suprimidos" in aviso and "no guarda datos de contacto" in despues)

    # 14. Panel de indicadores: KIE Server (casos, tareas y consulta avanzada de tiempos) y citas de app-web
    estado, _, html = admin.get("/admin/indicadores")
    comprobar("14 Panel de indicadores con casos abiertos, tareas pendientes y citas",
              estado == 200 and "Casos abiertos" in html and "Tareas pendientes" in html
              and "Pendientes de respuesta" in html and "KIE Server no está disponible" not in html)
    comprobar("14 Tiempo medio por tarea con la consulta avanzada de KIE Server",
              "<td>Evaluación médica</td>" in html and "consulta avanzada de KIE Server no está disponible" not in html,
              re.sub(r"\s+", " ", html[html.find("Tiempo medio"):][:400]))

    # 9. Temporizadores del proceso: instancia con plazos de segundos (KIE Server -> Kafka -> app-web -> SMTP)
    pid_t = kie("POST", "/containers/%s/processes/%s/instances" % (CONTENEDOR, PROCESO),
                {"plazoRecordatorioCita": "R1/PT8S", "plazoTareaVencida": "PT8S"})
    tid_t = tarea_de(medico, "medico", "Nuevo paciente", pid_t)
    medico.get("/medico/tasks/%d" % tid_t)
    datos = dict(DATOS_MEDICA, nombre="Rocío", apellidos="Temporizador", email="recordatorio@example.com")
    medico.post("/medico/tasks/%d/evaluacion-medica" % tid_t, datos)
    limite = time.time() + 90
    recordatorio = aviso = None
    while time.time() < limite and not (recordatorio and aviso):
        for cuerpo in leer_correos():
            if "aún no has respondido" in cuerpo and "Rocío Temporizador" in cuerpo:
                recordatorio = cuerpo
            if ("Estas tareas del proceso %d" % pid_t) in cuerpo and "Evaluación física" in cuerpo:
                aviso = cuerpo
        time.sleep(1)
    comprobar("9 Recordatorio de cita: el temporizador (KIE Server -> Kafka) reenvía la invitación sin respuesta",
              recordatorio is not None and "respuesta/confirmar?token=" in recordatorio)
    comprobar("9 Tarea vencida: el administrador recibe el aviso por correo", aviso is not None)
    _, _, html = admin.get("/admin/auditoria?accion=TAREA_VENCIDA")
    comprobar("9 Tarea vencida registrada en la auditoría (filtro por acción)",
              "TAREA_VENCIDA" in html and "Evaluación física" in html)

    # 10. Misma instancia: confirma, no acude, nueva propuesta, la cancela y fisio1 cierra el caso
    def esperar_reprogramacion(distinta_de=None):
        limite_r = time.time() + 40
        while time.time() < limite_r:
            tid = tarea_de(fisio1, "fisio1", "Reprogramar cita", pid_t)
            if tid and tid != distinta_de:
                return tid
            time.sleep(1)
        return None

    token_t = re.findall(r"respuesta/confirmar\?token=([0-9a-f-]{36})", recordatorio or "")
    anonimo.get("/respuesta/confirmar?token=" + (token_t[-1] if token_t else "x"))
    tid_f = tarea_de(fisio1, "fisio1", "Evaluación física", pid_t)
    estado, _, _ = fisio1.post("/fisio1/tasks/%d/no-acudio" % (tid_f or 0), {})
    comprobar("10 fisio1 registra que el paciente no acudió y la evaluación física vuelve a esperar",
              tid_f is not None and estado == 302 and tarea_de(fisio1, "fisio1", "Evaluación física", pid_t) is None)
    tid_r = esperar_reprogramacion()
    _, _, html = fisio1.get("/fisio1/tasks/%d" % (tid_r or 0))
    comprobar("10 La ausencia abre «Reprogramar cita» con su motivo", tid_r is not None and "no acudió" in html)
    fecha = (datetime.date.today() + datetime.timedelta(days=3)).isoformat() + "T11:00"
    fisio1.post("/fisio1/tasks/%d/reprogramar-cita" % (tid_r or 0), {"cerrarCaso": "false", "fechaCita": fecha})
    token_n, _ = esperar_correo(token_t[-1] if token_t else None)
    estado, _, html = anonimo.get("/respuesta/cancelar?token=%s" % token_n)
    comprobar("10 El paciente cancela la nueva cita con el enlace del correo",
              token_n is not None and estado == 200 and "Cita cancelada" in html)
    tid_c = esperar_reprogramacion(distinta_de=tid_r)
    _, _, html = fisio1.get("/fisio1/tasks/%d" % (tid_c or 0))
    estado, _, _ = fisio1.post("/fisio1/tasks/%d/reprogramar-cita" % (tid_c or 0),
                               {"cerrarCaso": "true", "motivoCierre": "No desea continuar con el tratamiento"})
    comprobar("10 Tras la cancelación, fisio1 cierra el caso y el proceso termina",
              "ha cancelado la cita" in html and estado == 302 and estado_instancia(pid_t) == 2)

    # 13.8 Monitorización
    estado, _, cuerpo = anonimo.get("/actuator/health/liveness")
    comprobar("13.8 app-web /actuator/health/liveness público -> UP", estado == 200 and '"UP"' in cuerpo)
    _, _, cuerpo = admin.get("/actuator/health")
    salud = json.loads(cuerpo)
    comprobar("13.8 Salud con detalle para admin: base de datos y KIE Server UP",
              salud.get("components", {}).get("db", {}).get("status") == "UP"
              and salud.get("components", {}).get("kieServer", {}).get("status") == "UP", cuerpo[:300])
    _, _, cuerpo = anonimo.get("/actuator/health")
    comprobar("13.8 Sin sesión la salud no muestra detalles", "components" not in cuerpo)
    with urllib.request.urlopen(RESUMEN_API + "/actuator/health", timeout=30) as r:
        comprobar("13.8 resumen-api /actuator/health sin clave -> UP", r.status == 200 and '"UP"' in r.read().decode())

    # Logout
    estado, cab, _ = medico.post("/logout", {})
    comprobar("Logout -> /login?logout", estado == 302 and cab.get("Location", "").endswith("/login?logout"))
    estado, _, _ = medico.get("/tasks")
    comprobar("Tras el logout la sesión ya no es válida", estado == 302)

    # Límite de peticiones a las rutas públicas con token (al final: deja la IP limitada durante un minuto)
    limite = int(os.environ.get("PUBLICO_MAX_PETICIONES_MINUTO", "30"))
    respuestas = [anonimo.get("/respuesta/confirmar?token=00000000-0000-0000-0000-000000000000")
                  for _ in range(limite + 5)]
    limitadas = [cab for estado, cab, _ in respuestas if estado == 429]
    comprobar("Límite de peticiones: una ráfaga a una ruta pública con token acaba en 429 con Retry-After",
              limitadas and limitadas[0].get("Retry-After", "").isdigit(), "%d respuestas 429" % len(limitadas))

    print("\nRESUMEN: %d/%d comprobaciones correctas" % (sum(1 for r in resultados if r[0]), len(resultados)))
    print("INSTANCIA_PRINCIPAL=%d TOKEN_RESUMEN=%s TOKEN_CITA=%s" % (pid, token_resumen, token))
    return 0 if all(r[0] for r in resultados) else 1


if __name__ == "__main__":
    sys.exit(main())
