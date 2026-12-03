"""Mejora 18: recorrido completo del proceso en un navegador real (Playwright, Chromium sin ventana) contra la pila en
marcha, como lo haría cada usuario: medico inicia el caso y completa la evaluación médica con cita; el paciente
confirma la cita desde el enlace de su correo; fisio1 completa la evaluación física y la prescripción; fisio2 diseña
y publica el entrenamiento, y el paciente abre su resumen y registra una sesión. Con SEGURIDAD_MODO=oidc, cada
profesional inicia sesión en la página de Keycloak.

Guarda una captura de cada pantalla en E2E_CAPTURAS (scripts/e2e/salida/capturas por defecto).
Uso: python scripts/e2e/navegador_e2e.py <fichero-de-correos-del-sumidero>
  E2E_APP: dirección de app-web (https://localhost por defecto, a través del proxy; certificado local aceptado)
"""
import datetime
import email
import os
import re
import sys
import time
import urllib.parse

from playwright.sync_api import Error as ErrorPlaywright
from playwright.sync_api import expect, sync_playwright

APP = os.environ.get("E2E_APP", "https://localhost").rstrip("/")
CORREOS = sys.argv[1]
CAPTURAS = os.environ.get("E2E_CAPTURAS", "scripts/e2e/salida/capturas")
OIDC = os.environ.get("SEGURIDAD_MODO", "bd") == "oidc"
ESPERA_MS = 30_000
resultados = []
capturas = []
os.makedirs(CAPTURAS, exist_ok=True)


def clave(usuario):
    return os.environ.get("USER_%s_PASSWORD" % usuario.upper(), usuario)


def comprobar(descripcion, condicion, detalle=""):
    resultados.append(bool(condicion))
    print(("[OK]    " if condicion else "[FALLO] ") + descripcion + (" -> " + detalle if detalle and not condicion else ""),
          flush=True)
    return condicion


def captura(pagina, nombre):
    capturas.append(nombre)
    pagina.screenshot(path=os.path.join(CAPTURAS, "%02d-%s.png" % (len(capturas), nombre)), full_page=True)


# ------------------------------------------------------------------ correos del sumidero SMTP

def correos_para(destinatario):
    """Texto de los correos enviados a ese destinatario (los de cita con fecha son MIME con un adjunto)."""
    try:
        bruto = open(CORREOS, encoding="utf-8").read()
    except FileNotFoundError:
        return []
    textos = []
    for trozo in bruto.split("=====FIN=====\n"):
        if not trozo.strip():
            continue
        mensaje = email.message_from_string(trozo)
        if destinatario not in (mensaje.get("To") or ""):
            continue
        partes = [p for p in mensaje.walk() if p.get_content_type() == "text/plain" and not p.get_filename()]
        textos.append("".join(p.get_payload(decode=True).decode("utf-8") for p in partes))
    return textos


def enlace_en_correo(destinatario, patron, segundos=60):
    """Ruta (con su consulta) del primer enlace que cumple el patrón en los correos al destinatario."""
    limite = time.time() + segundos
    while time.time() < limite:
        for texto in correos_para(destinatario):
            m = re.search(r"https?://\S*?(" + patron + r")", texto)
            if m:
                return m.group(1)
        time.sleep(1)
    return None


# ------------------------------------------------------------------ navegador

class Usuario:
    """Contexto de navegador propio (cookies y sesión) para cada persona."""

    def __init__(self, navegador, nombre=None):
        self.contexto = navegador.new_context(ignore_https_errors=True, locale="es-ES",
                                              viewport={"width": 1280, "height": 900})
        self.contexto.set_default_timeout(ESPERA_MS)
        self.pagina = self.contexto.new_page()
        self.nombre = nombre
        if nombre:
            self.entrar()

    def ir(self, ruta):
        respuesta = self.pagina.goto(APP + ruta)
        # Rutas públicas: el límite por IP (mejora 6) puede estar agotado por el checklist anterior
        for _ in range(4):
            if respuesta is None or respuesta.status != 429:
                break
            time.sleep(20)
            respuesta = self.pagina.goto(APP + ruta)
        return respuesta

    def entrar(self):
        p = self.pagina
        if OIDC:
            # app-web lleva a la página de login de Keycloak (por el proxy) y vuelve a su área
            self.ir("/tasks")
            p.locator("#username").fill(self.nombre)
            p.locator("#password").fill(clave(self.nombre))
            p.locator("#kc-login").click()
        else:
            self.ir("/login")
            p.locator('input[name="username"]').fill(self.nombre)
            p.locator('input[name="password"]').fill(clave(self.nombre))
            p.locator('form button[type="submit"]').first.click()
        p.wait_for_url(re.compile(re.escape(APP) + r"/(medico|fisio1|fisio2|admin|tasks)?$"))

    def abrir_tarea(self, nombre_tarea, pid):
        """Abre la tarea de la instancia desde el listado (como haría el usuario)."""
        self.ir("/tasks")
        fila = self.pagina.locator("li").filter(has_text=re.compile(r"Instancia %d(\D|$)" % pid)).filter(
            has_text=nombre_tarea)
        expect(fila).to_have_count(1)
        fila.locator("a.boton").click()
        expect(self.pagina.locator("#formulario")).to_be_visible()

    def rellenar(self, datos):
        """Rellena el formulario de la tarea según el tipo de cada control."""
        for nombre, valor in datos.items():
            control = self.pagina.locator('#formulario [name="%s"]' % nombre).first
            etiqueta = control.evaluate("e => e.tagName.toLowerCase() + ':' + (e.type || '')")
            if etiqueta.startswith("select"):
                control.select_option(valor)
            elif etiqueta == "input:checkbox":
                control.set_checked(bool(valor))
            else:
                control.fill(valor)

    def enviar(self, destino=r"/tasks$"):
        self.pagina.locator('#formulario [type="submit"]').first.click()
        self.pagina.wait_for_url(re.compile(destino))

    def cerrar(self):
        self.contexto.close()


def paso(descripcion, funcion):
    """Ejecuta un paso; si falla, lo anota (con captura de la pantalla) y sigue con el resto si puede."""
    try:
        return comprobar(descripcion, funcion() is not False)
    except (ErrorPlaywright, AssertionError) as e:
        return comprobar(descripcion, False, str(e).splitlines()[0][:300])


def main():
    sello = datetime.datetime.now().strftime("%H%M%S")
    paciente = "navegador.%s@example.com" % sello
    fecha_cita = (datetime.date.today() + datetime.timedelta(days=12)).isoformat() + "T10:30"
    estado = {}

    with sync_playwright() as pw:
        navegador = pw.chromium.launch()
        medico = Usuario(navegador, "medico")

        def iniciar_caso():
            p = medico.pagina
            medico.ir("/medico")
            p.get_by_role("button", name="Iniciar nueva evaluación médica").click()
            mensaje = p.locator(".mensaje").filter(has_text="Se ha iniciado una nueva evaluación médica")
            expect(mensaje).to_be_visible()
            estado["pid"] = int(re.search(r"instancia (\d+)", mensaje.inner_text()).group(1))
            captura(p, "caso-iniciado")
        if not paso("medico inicia un caso desde su área", iniciar_caso):
            return

        pid = estado["pid"]
        print("        instancia %d, paciente %s" % (pid, paciente))

        def evaluacion_medica():
            medico.abrir_tarea("Evaluación médica", pid)
            medico.rellenar({
                "nombre": "Lucía", "apellidos": "Navegador %s" % sello, "edad": "45", "email": paciente,
                "patologias": "Dolor lumbar recurrente", "peso": "72.5", "altura": "168", "tensionArterial": "120/80",
                "frecuenciaCardiacaReposo": "68", "nivelActividad": "MODERADO", "riesgoCardiovascular": "BAJO",
                "dolorActual": "4", "zonaDolor": "Zona lumbar", "objetivoPrincipal": "FUERZA",
                "necesitaRevisionFisio": True, "fechaCitaFisio": fecha_cita})
            captura(medico.pagina, "evaluacion-medica")
            medico.enviar()
        paso("medico completa la evaluación médica con cita de fisioterapia", evaluacion_medica)
        medico.cerrar()

        def confirmar_cita():
            ruta = enlace_en_correo(paciente, r"/respuesta/confirmar\?token=[0-9a-f-]{36}")
            assert ruta, "sin correo de cita para " + paciente
            visitante = Usuario(navegador)
            visitante.ir(ruta)
            expect(visitante.pagina.locator(".mensaje-exito")).to_be_visible()
            captura(visitante.pagina, "cita-confirmada")
            visitante.cerrar()
        paso("el paciente confirma la cita desde el enlace del correo (sin iniciar sesión)", confirmar_cita)

        fisio1 = Usuario(navegador, "fisio1")

        def evaluacion_fisica():
            fisio1.abrir_tarea("Evaluación física", pid)
            fisio1.rellenar({
                "dolorEscala": "4", "limitacionFuncional": "Molestia al flexionar el tronco",
                "rangoMovimiento": "Flexión lumbar ligeramente limitada", "observacionesPostura": "Ligera hiperlordosis",
                "nivelMovilidad": "MEDIO", "equilibrio": "MEDIO", "fuerzaGeneral": "BAJO",
                "recomendacionesFisio": "Movilidad y fortalecimiento progresivo"})
            captura(fisio1.pagina, "evaluacion-fisica")
            fisio1.enviar()
        paso("fisio1 completa la evaluación física (ya confirmada la cita)", evaluacion_fisica)

        def prescripcion():
            fisio1.abrir_tarea("Prescripción física", pid)
            fisio1.rellenar({"duracionSemanas": "8", "frecuenciaSemanal": "3",
                             "objetivoPrincipal": "Mejorar la movilidad lumbar y la fuerza",
                             "tipoTrabajo": "Movilidad y fuerza", "restricciones": "Sin impactos"})
            captura(fisio1.pagina, "prescripcion")
            fisio1.enviar()
        paso("fisio1 completa la prescripción física", prescripcion)
        fisio1.cerrar()

        fisio2 = Usuario(navegador, "fisio2")

        def diseno():
            fisio2.abrir_tarea("Diseño de entrenamiento", pid)
            fisio2.rellenar({"nombrePlan": "Plan del navegador %s" % sello,
                             "indicacionesGenerales": "Calentar 5 minutos. Realizar los ejercicios sin dolor.",
                             "observacionesEntrenador": "Progresar según tolerancia"})
            for ejercicio in ("Movilidad de cadera", "Puente de glúteo"):
                fisio2.pagina.locator('input[name="ejercicioIds"][data-nombre="%s"]' % ejercicio).check()
            captura(fisio2.pagina, "diseno")
            fisio2.enviar()
        paso("fisio2 diseña el entrenamiento con ejercicios del catálogo", diseno)

        def publicar():
            fisio2.abrir_tarea("Subir entrenamiento", pid)
            expect(fisio2.pagina.get_by_text("Plan del navegador %s" % sello)).to_be_visible()
            captura(fisio2.pagina, "subir")
            # Tras publicar, fisio2 ve el resumen tal como lo verá el paciente
            fisio2.enviar(r"/entrenamiento/resumen/[0-9a-f-]{36}$")
            expect(fisio2.pagina.get_by_text("Entrenamiento publicado")).to_be_visible()
            captura(fisio2.pagina, "publicado")
        paso("fisio2 publica el entrenamiento (resumen-api) y ve el resumen del paciente", publicar)
        fisio2.cerrar()

        def resumen_y_sesion():
            ruta = enlace_en_correo(paciente, r"/entrenamiento/resumen/[0-9a-f-]{36}")
            assert ruta, "sin correo con el enlace al resumen para " + paciente
            visitante = Usuario(navegador)
            visitante.ir(ruta)
            p = visitante.pagina
            expect(p.get_by_text("Plan del navegador %s" % sello).first).to_be_visible()
            expect(p.get_by_text("Movilidad de cadera").first).to_be_visible()
            captura(p, "resumen")
            p.locator('input[name="dolor"]').fill("2")
            p.locator('input[name="esfuerzo"]').fill("6")
            p.locator('textarea[name="comentario"]').fill("Primera sesión desde el navegador")
            p.get_by_role("button", name="Registrar sesión").click()
            expect(p.get_by_text("Sesión registrada")).to_be_visible()
            captura(p, "sesion-registrada")
            visitante.cerrar()
        paso("el paciente abre su resumen desde el correo y registra una sesión", resumen_y_sesion)

        navegador.close()


if __name__ == "__main__":
    print("Recorrido en el navegador contra %s (modo %s)" % (APP, "oidc" if OIDC else "bd"), flush=True)
    main()
    correctas = sum(resultados)
    print("\nRESUMEN: %d/%d pasos correctos en el navegador" % (correctas, len(resultados)))
    sys.exit(0 if resultados and correctas == len(resultados) else 1)
