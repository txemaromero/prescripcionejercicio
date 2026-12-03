# Prescripción de ejercicio físico

Una aplicación web coordina un proceso multidisciplinar
—médico, dos fisioterapeutas y paciente— de evaluación, prescripción, diseño y publicación del
entrenamiento y seguimiento. El flujo está modelado en **BPMN 2.0** y se ejecuta en **jBPM / KIE Server**.

> Prototipo. Usa exclusivamente **datos ficticios**; no es una herramienta clínica ni toma
> decisiones médicas automáticas.

> **Versiones.** `main` incluye una primera serie de ocho mejoras (numeradas 13.1–13.8): propiedad de
> tareas, CSRF y enlaces con caducidad/revocación, usuarios en base de datos, reprogramación de citas, Kafka con
> reintentos y DLT, correo con el enlace al resumen, PDF/versionado/catálogo y contenedores con monitorización.
> Ver [Mejoras implementadas](#mejoras-implementadas).

## Demostración

![Recorrido guiado por la aplicación](demo.webp)

Recorrido guiado de 14 min 35 s, grabado con la aplicación en marcha y con datos ficticios. La animación lleva
subtítulos en español, sin sonido. Incluye:

- **El proceso BPMN:** sus tareas, decisiones, temporizadores y el subproceso de reprogramación.
- **El caso completo de una paciente:**
  - evaluación médica y cita, que la paciente reprograma desde su correo;
  - evaluación física, prescripción, y diseño y publicación del plan;
  - resumen y PDF, y registro de sesiones;
  - seguimientos con una nueva versión del plan, hasta el alta.
- **Los temporizadores:** recordatorio de la cita y aviso de tarea vencida. Después, una ausencia, una cancelación
  y el cierre del caso.
- **La administración:** usuarios, catálogo, auditoría, protección de datos, indicadores y salud.

Detalles técnicos:

- grabación con Playwright (Chromium);
- narración con edge-tts (voz `es-ES-XimenaNeural`), de la que salen también los subtítulos;
- montaje con ffmpeg: 1920×1080, 10 fotogramas por segundo.

## Arquitectura

```
                ┌──────────────── Docker Compose ────────────────────────┐
 navegador ──►  │ KIE Server + Business Central :8080  (jBPM 7.73)        │
     │          │ Apache Kafka 4.2.0 (KRaft)   :9092  emails, emails.DLT, │
     │          │                    proceso.* (temporizadores del BPMN)  │
     ▼          │ PostgreSQL 16.14 :5432  BD prescripcion y BD resumenes  │
 app-web :9090 ─┤ perfil «apps»: app-web, resumen-api y proxy HTTPS :443  │
 (Spring Boot)  └─────────────────────────────────────────────────────────┘
     │  ◄─ HTTPS :443 (perfil «apps»): navegador → proxy Caddy → app-web
     │  REST (wbadmin + userId)  → KIE Server: procesos, tareas y señal SolicitudNuevaCita
     │  JPA                      → prescripcion: catálogo, email_envio, usuario, evento_auditoria
     │  Kafka → consumidor → SMTP → correos al paciente (cita con token, enlace al resumen)
     │  ◄─ Kafka: mensajes de los temporizadores del proceso que publica KIE Server (mejora 9)
     └─ REST + X-API-Key → resumen-api :9091 (Spring Boot) → resumenes: resumen_entrenamiento
```

| Componente | Versión | Puerto |
|---|---|---|
| Java | 17 (el kjar se compila con bytecode 11, ver *Desviaciones*) | — |
| Spring Boot (`app-web`, `resumen-api`) | 4.2.0 (Spring Framework 7.1, Jackson 3) | 9090 / 9091 |
| jBPM / KIE Server / Business Central | 7.73.0.Final (imagen `prescripcion/kie`: `quay.io/kiegroup/jbpm-server-full:7.73.0.Final` + adaptador de Keycloak 13.0.1, `kie/Dockerfile`) | 8080 |
| PostgreSQL | 16.14 | 5432 |
| Apache Kafka | 4.2.0 (KRaft, un nodo) | 9092 (interno `kafka:29092`) |
| Proxy HTTPS (Caddy, perfil «apps») | 2.11.9 | 80 → 443 |
| Keycloak (perfil «keycloak», `SEGURIDAD_MODO=oidc`) | 26.8.2 (`quay.io/keycloak/keycloak`) | 8180 (interno 8080, `/auth`) |
| Prometheus (perfil «observabilidad») | 3.16.0 (`prom/prometheus`) | 9099 (interno 9090) |
| Grafana · Loki · Tempo · Alloy (perfil «observabilidad») | 13.3.2 · 3.7.11 · 2.10.10 · 1.22.0 (`grafana/*`) | 3000 · 3100 · 3200 y 4318 (OTLP) · — |

## Estructura del repositorio

```
├── demo.webp                 Demostración guiada de la aplicación (ver *Demostración*)
├── docker-compose.yml        Infraestructura (kie, kafka, postgres) y perfil «apps» (app-web, resumen-api)
├── .env.example              Plantilla de configuración (.env no se versiona)
├── .dockerignore             Contexto de la imagen de app-web (raíz del repositorio)
├── kie/                      Imagen de KIE Server + Business Central con el adaptador de Keycloak y arranque por modo
├── keycloak/realm-prescripcion.json   Realm de Keycloak (roles, usuarios y clientes; secretos desde .env)
├── caddy/Caddyfile           Proxy HTTPS (app-web y, con Keycloak, /auth)
├── postgres/                 postgres-admin: base de datos de resumen-api y copias de seguridad
├── estudios/apache-kie/      Estudio de Apache KIE (sucesor de jBPM 7) y su prueba con el BPMN del proyecto
├── observabilidad/           Prometheus, Loki, Tempo, Alloy y Grafana (orígenes de datos y panel del proyecto)
├── scripts/
│   ├── verificar-infra.sh        Comprueba los contenedores de la infraestructura
│   ├── deploy-kjar.sh            Construye y despliega el kjar en KIE Server (idempotente)
│   ├── verificar-kie.sh          Prueba de humo: inicia una instancia y busca la tarea de `medico`
│   ├── restaurar-copia.sh        Restaura una base de datos desde una copia de seguridad
│   ├── import-business-central.sh  Alternativa manual: importar el proceso en Business Central
│   ├── kie-add-users.sh          Opcional: alta de usuarios en el realm de KIE (ver *Problemas*)
│   └── e2e/                      Checklist E2E, recorrido en un navegador real, sumidero SMTP de pruebas y verificación
│                                 de HTTPS, de la observabilidad y de las bases de datos y sus copias
├── proceso-bpmn/             kjar es.prescripcionejercicio:exercise-prescription:1.0.0-SNAPSHOT
│   └── src/main/{java/es/prescripcionejercicio (objetos de datos), resources/es/prescripcionejercicio/PrescripcionEjercicio.bpmn}
├── app-web/                  Aplicación web (Thymeleaf, Security, JPA, Kafka, Mail, cliente KIE) + Dockerfile
│   └── src/main/resources/db/migration/   Migraciones Flyway de sus tablas
└── resumen-api/              Servicio REST de resúmenes + Dockerfile
    └── src/main/resources/db/migration/   Migraciones Flyway de su tabla
```

## Instalación

### 1. Requisitos previos
- Java 17 (JDK). No hace falta instalar Maven: cada módulo incluye Maven Wrapper (`mvnw`).
- Docker Desktop con Docker Compose, Git y un navegador.
- Opcional: una cuenta de correo **de pruebas** con acceso SMTP (p. ej. Gmail con contraseña de aplicación).
- En Windows, ejecuta los scripts con **Git Bash**.
- En Apple Silicon, la imagen de jBPM solo existe para `amd64` y se ejecuta emulada (más lenta).

### 2. Descarga y configuración
```bash
git clone <url-del-repositorio> prescripcionejercicio
cd prescripcionejercicio
cp .env.example .env     # edita contraseñas de PostgreSQL y, si quieres correo real, MAIL_*
```

### 3. Inicio de los servicios Docker
```bash
docker compose up -d
./scripts/verificar-infra.sh      # Business Central, KIE Server (200), Kafka, psql y la BD de resumen-api
```
KIE Server y Business Central tardan varios minutos en arrancar (`docker compose logs -f kie`). La primera vez,
Compose construye la imagen `prescripcion/kie` (la oficial más el adaptador de Keycloak, `kie/Dockerfile`); con
`SEGURIDAD_MODO=bd` (por defecto) KIE Server funciona igual que con la imagen oficial.
Business Central: <http://localhost:8080/business-central> (usuario `wbadmin` / `wbadmin`).

### 4. Incorporación del proceso BPMN
**Opción automatizada (recomendada):**
```bash
./scripts/deploy-kjar.sh          # mvn clean install del kjar (con sus tests) + copia al repositorio
                                  # Maven del contenedor + PUT /containers/exercise-prescription_1.0.0-SNAPSHOT
./scripts/verificar-kie.sh        # inicia una instancia y comprueba que `medico` ve «Evaluación médica»
```
El script es idempotente (si el contenedor existe, lo elimina y lo vuelve a crear). Tras reiniciar el
contenedor `kie`, vuelve a ejecutarlo (`--sin-build` reutiliza el kjar ya construido).

**Opción manual con Business Central:**
1. *Menú → Diseño → Proyectos* → espacio **MySpace** → *Añadir proyecto*: nombre `exercise-prescription`,
   Group ID `es.prescripcionejercicio`, Artifact ID `exercise-prescription`, versión `1.0.0-SNAPSHOT`.
2. `./scripts/import-business-central.sh` (clona el repositorio Git interno, copia `proceso-bpmn/` sin
   `.git/` ni `src/test/` y hace *push* a `master`). Los tests del BPMN no se suben: el *build* de Business
   Central compila también `src/test` pero sin las dependencias de test, y fallaría.
3. En Business Central, abre el proyecto y pulsa **Build** y después **Deploy**.

Usa una vía u otra. Business Central no deja crear el proyecto si el GAV `es.prescripcionejercicio:exercise-prescription:1.0.0-SNAPSHOT`
ya está en el repositorio Maven del contenedor (por ejemplo, tras `deploy-kjar.sh`): ver *Problemas frecuentes*.

### 5. Ejecución de las aplicaciones
Se necesitan dos terminales en la raíz del repositorio (las apps leen la configuración de `.env`):
```bash
# Terminal 1: servicio de resúmenes (puerto 9091)
cd resumen-api && set -a && source ../.env && set +a && ./mvnw spring-boot:run

# Terminal 2: aplicación web (puerto 9090). Requiere el kjar instalado en ~/.m2 (lo hace deploy-kjar.sh,
# o bien: ./proceso-bpmn/mvnw -f proceso-bpmn install)
cd app-web && set -a && source ../.env && set +a && ./mvnw spring-boot:run
```
La aplicación queda disponible en <http://localhost:9090>.

**Alternativa en contenedores (mejora 13.8).** En lugar de las dos terminales:
```bash
docker compose --profile apps up -d --build     # infraestructura + resumen-api + app-web
./scripts/deploy-kjar.sh                         # o la vía de Business Central (paso 4)
docker compose logs -f app-web                   # logs en JSON (formato ECS)
```
Las imágenes se construyen con Maven dentro de Docker; app-web usa la raíz del repositorio como contexto para
compilar antes el kjar. `deploy-kjar.sh` compila el kjar con el Java 17 del equipo (en un clon recién hecho
no existe `proceso-bpmn/target`, así que `--sin-build` solo sirve para redesplegar); sin Java, despliega el
proceso con Business Central (paso 4). Las direcciones internas (`postgres`, `kafka:29092`, `kie`,
`resumen-api`) las fija Compose; el resto de variables sale de `.env`.

**HTTPS.** Con este perfil, la aplicación también se abre en <https://localhost> a través del proxy Caddy
(`caddy/Caddyfile`). El puerto 80 redirige a HTTPS.
- **Certificado local:** Caddy firma el certificado de `localhost` con su propia autoridad. El navegador
  avisa hasta que confíes en ella. Para confiar, exporta la raíz e impórtala como autoridad de confianza:
  `docker compose --profile apps exec proxy cat /data/caddy/pki/authorities/local/root.crt > caddy-raiz.crt`.
- **Despliegue real:** en `.env`, `DOMINIO=<tu dominio>` y `APP_BASE_URL=https://<tu dominio>`, con los
  puertos 80 y 443 accesibles desde Internet. Caddy obtiene el certificado de Let's Encrypt y app-web añade
  HSTS. En `localhost` no lo añade, para no forzar HTTPS en `http://localhost:9090`.
- **Detrás del proxy:** app-web aplica las cabeceras `X-Forwarded-*`. Así ve la IP real del cliente, redirige
  con `https` y marca la cookie de sesión como `Secure`.
- **Puertos directos:** 9090, 9091, 8080, 5432 y 9092 solo escuchan en `127.0.0.1`. Desde la red solo se
  llega al proxy.
- **Comprobación:** `./scripts/e2e/verificar-https.sh` revisa la redirección, el certificado, la cookie, las
  redirecciones con `https` y un login completo.

### Usuarios de prueba
| Usuario | Contraseña (por defecto) | Rol | Área |
|---|---|---|---|
| `medico` | `medico` | MEDICO | `/medico` |
| `fisio1` | `fisio1` | FISIO1 | `/fisio1` |
| `fisio2` | `fisio2` | FISIO2 | `/fisio2` |
| `admin` | `admin` | ADMIN | `/admin` (acceso a todas las áreas y tareas) |

Los usuarios están en la tabla `usuario` (contraseñas BCrypt). Se crean al primer arranque con las
contraseñas de `USER_*_PASSWORD` de `.env`; después las cambia el administrador en **Gestión de usuarios**,
donde también puede desactivar cuentas. El paciente no tiene cuenta: usa enlaces con token.

## Manual de usuario

1. **Inicio de sesión.** Abre <http://localhost:9090>, introduce usuario y contraseña y pulsa **Entrar**.
   Cada perfil aterriza en su área.
2. **Inicio del proceso.** `medico` pulsa **Iniciar nueva evaluación médica** y después **Ver mis tareas**.
3. **Evaluación médica.** Abre la tarea («Nuevo paciente»), rellena los datos (o pulsa **Rellenar datos de
   prueba**) y marca **Necesita revisión por fisioterapeuta** si procede. Puede indicar la fecha y hora de la
   cita con fisioterapia (opcional). **Completar evaluación médica**. Sin revisión, el proceso termina.
4. **Confirmación de la cita (paciente).** Recibe un correo con tres enlaces: *Confirmar cita*, *Solicitar
   nueva cita* o *No podré acudir (cancelar la cita)*, válidos 7 días y de un solo uso. Si no responde, el proceso
   le recuerda la cita (ver *Temporizadores del proceso*). Hasta que confirma, `fisio1` no ve la evaluación física.
   Si la cita tiene fecha (indicada por el médico o en una reprogramación), el correo lleva el archivo `cita.ics`
   para añadirla al calendario. Al confirmar también puede descargarlo, y una propuesta nueva sustituye a la anterior
   en el calendario (mismo UID, `SEQUENCE` mayor). La zona horaria, la duración y el lugar se configuran con
   `CITA_ZONA`, `CITA_DURACION_MINUTOS` y `CITA_LUGAR`.
   - Si pide otra fecha o cancela, `fisio1` recibe la tarea **Reprogramar cita** («Citas pendientes de
     reprogramar»), con el motivo. Ahí propone fecha, hora y observaciones, y el paciente recibe un correo nuevo;
     los enlaces anteriores dejan de valer.
   - También puede **cerrar el caso** con un motivo: el proceso termina y los enlaces dejan de valer.
   - Si el paciente confirmó pero no acudió, `fisio1` pulsa **Registrar que no acudió** en la evaluación física. La
     evaluación vuelve a esperar una cita confirmada y se abre la misma tarea.
   - Todo puede repetirse tantas veces como haga falta.
5. **Evaluación física** (`fisio1`). Muestra los datos del médico; completa evaluación funcional, niveles y
   recomendaciones.
6. **Prescripción física** (`fisio1`). Duración, frecuencia, objetivo, tipo de trabajo, restricciones y
   observaciones.
7. **Diseño del entrenamiento** (`fisio2`). Nombre del plan, indicaciones, observaciones y selección de
   ejercicios del catálogo (al menos uno), con la imagen y el vídeo de cada ejercicio si los tiene.
8. **Publicación** (`fisio2`). Revisa el plan y pulsa **Publicar entrenamiento**: se guarda en `resumen-api`
   (como versión 1, 2… de esa instancia), se abre el resumen y el paciente recibe un correo con el enlace.
9. **Consulta del resumen (paciente).** `http://localhost:9090/entrenamiento/resumen/{token}` sin iniciar
   sesión; **Descargar PDF** lo genera el servidor y **Imprimir** usa el navegador. Una versión antigua avisa
   de que hay otra más reciente y enlaza a ella. El administrador puede **revocar el enlace**. Cada ejercicio
   muestra cómo se hace: la imagen y el enlace **Ver vídeo** del catálogo. Los tiene que añadir el administrador
   en **Catálogo de ejercicios**, que admite imagen PNG, JPEG o WebP de hasta `CATALOGO_IMAGEN_MAX_KB` (2048) y
   un enlace https al vídeo. El PDF incluye las imágenes PNG y JPEG.
   En **Tu progreso** el paciente registra cada sesión hecha: fecha, dolor de 0 a 10, esfuerzo de 1 a 10 y un
   comentario opcional (una por día, desde la publicación del plan y nunca futura). Ve cuántas lleva frente a las
   previstas hasta hoy: frecuencia semanal × semanas transcurridas, sin pasar de la duración.
10. **Seguimiento fisioterapéutico** (`fisio1`). Muestra la adherencia registrada por el paciente: sesiones hechas
    frente a las previstas, dolor y esfuerzo medios y las últimas sesiones con sus comentarios. El campo
    **Adherencia (%)** llega rellenado con ese cálculo. Si marca **Requiere seguimiento médico**, decide el médico;
    si no, **Es necesario cambiar la prescripción** vuelve a la prescripción y, si no se marca, se programa
    otro seguimiento.
11. **Seguimiento médico** (`medico`). Si el paciente no continúa, el proceso finaliza; si continúa, puede
    volver a la prescripción o a un nuevo seguimiento fisioterapéutico.
12. **Cierre de sesión.** **Cerrar sesión** invalida la sesión y vuelve a la página de acceso.
13. **Administración** (`admin`). Desde su área tiene:
    - **Gestión de usuarios**.
    - **Catálogo de ejercicios**: alta y edición de tipos y ejercicios, con su imagen y su vídeo, y
      activar/desactivar. No se borra nada, porque los entrenamientos publicados guardan el nombre del ejercicio.
    - **Auditoría**: accesos, tareas, respuestas por token y cambios.
    - **Tareas vencidas**.
    - **Protección de datos**.
    - **Indicadores**:
      - Casos abiertos.
      - Tareas pendientes por tipo, con la antigüedad de la más antigua y las vencidas pasado
        `PLAZO_TAREA_VENCIDA`.
      - Tiempo medio de cada tarea, desde que se crea hasta que se completa. Lo calcula una consulta avanzada de
        KIE Server sobre su histórico de tareas, que app-web registra la primera vez.
      - Citas de los últimos 90 días por respuesta, con reprogramaciones y recordatorios.
      - Sesiones registradas por los pacientes.

### Probar sin cuenta SMTP
Sin credenciales válidas, la notificación queda en `ERROR` y el flujo continúa. Para simular la respuesta
del paciente, obtén el token y abre el enlace:
```bash
docker compose exec postgres psql -U prescripcion -d prescripcion -c \
  "select process_instance_id, estado_envio, estado_respuesta, token_respuesta from email_envio order by id desc limit 5;"
# http://localhost:9090/respuesta/confirmar?token=<token_respuesta>
```
Para ver el evento en Kafka (en Git Bash, `MSYS_NO_PATHCONV=1` evita que `/opt/...` se convierta en una ruta de Windows):
```bash
MSYS_NO_PATHCONV=1 docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic emails --from-beginning
```

### resumen-api por línea de comandos
```bash
K="X-API-Key: $RESUMEN_API_KEY"                            # la clave de .env (sin ella: 401)
curl -i -X POST http://localhost:9091/api/resumenes -H "$K" -H 'Content-Type: application/json' --data-binary @resumen.json
curl -i -H "$K" http://localhost:9091/api/resumenes/<token>        # 200 (con version y ultimaVersion)
curl -i -H "$K" http://localhost:9091/api/resumenes/no-existe      # 404 (JSON de error estándar)
curl -i -H "$K" -X DELETE http://localhost:9091/api/resumenes/<token>   # 204: revoca; el GET pasa a 410
# Derechos del paciente (los usa /admin/privacidad): el email va en el cuerpo
curl -s -H "$K" -H 'Content-Type: application/json' -d '{"email":"paciente@example.com"}'      http://localhost:9091/api/privacidad/consulta                 # sus resúmenes (sin tokens)
curl -s -H "$K" -H 'Content-Type: application/json' -d '{"email":"paciente@example.com"}'      http://localhost:9091/api/privacidad/supresion                # {"resumenesBorrados": n}
curl -s http://localhost:9091/actuator/health                    # salud, sin clave
```
En Git Bash para Windows usa `--data-binary @fichero.json` (UTF-8): con `-d '...'` los acentos se envían
en la codificación de la consola y el servicio responde 400.

## Pruebas automatizadas

```bash
./proceso-bpmn/mvnw -f proceso-bpmn verify   # 21 tests jbpm-test (motor en memoria)
./resumen-api/mvnw  -f resumen-api verify    # 33 tests (WebMvcTest, DataJpaTest, integración H2, migraciones, PostgreSQL)
./proceso-bpmn/mvnw -f proceso-bpmn install && ./app-web/mvnw -f app-web verify   # 269 tests
```
El workflow [`tests.yml`](.github/workflows/tests.yml) de GitHub Actions ejecuta estos comandos en cada *push* a
`main` y en cada *pull request*, con una tabla de totales por módulo en el resumen de la ejecución. También se
puede lanzar a mano, sin cambios en el código (`gh workflow run tests.yml --ref main` o «Run workflow» en la
pestaña *Actions*).

Casi todas las pruebas funcionan sin Docker: H2 sustituye a PostgreSQL, el cliente de KIE Server se simula con
Mockito, hay un KIE Server simulado por HTTP que responde con respuestas capturadas de uno real
(`src/test/resources/kie/`) para validar el cliente REST, Kafka se prueba con un broker embebido (KRaft) y
`resumen-api` con `MockRestServiceServer`.

**Con PostgreSQL y Kafka reales (Testcontainers).** `ContenedoresTest` de cada app arranca en contenedores las
mismas versiones que `docker-compose.yml` (`postgres:16.14` y, en app-web, `apache/kafka:4.2.0`) con el perfil
`contenedores`: el esquema lo crean las migraciones de Flyway y Hibernate lo valida, la invitación de cita viaja por
el broker real hasta el correo con los datos cifrados en PostgreSQL, las imágenes del catálogo se guardan en `bytea`
y resumen-api devuelve en la consulta la misma fecha del alta y suprime por email. Sin Docker, esas clases se omiten
(*Skipped*); en GitHub Actions se ejecutan siempre.

| Módulo | Cobertura principal |
|---|---|
| proceso-bpmn | Todos los caminos del proceso, propagación de variables, propietarios potenciales, nombre visible/TaskName, temporizadores (recordatorio cíclico, tareas vencidas sin interrumpirlas, plazos por defecto), el cierre del caso desde la reprogramación (fin «terminate» del proceso) y el subproceso de reprogramación (señal, varias reprogramaciones, instancia terminada) |
| resumen-api | 201 + token + `Location`, 200, 404 con error JSON estándar, 400 de validación, unicidad del token, clave de API (401), caducidad y revocación (410), versionado, salud, cifrado en reposo, plazo de conservación, derechos del paciente (consulta y supresión) y migraciones Flyway |
| app-web | Seguridad (login con usuarios en BD, CSRF, aterrizaje por rol, 403 entre áreas, tareas y POST, propiedad de cada tarea), filtro de tareas por perfil, claim/start según estado, mapa de variables de cada `completeTask`, reglas de `cambiaPrescripcion`, catálogo y su administración, notificaciones (reintentos, DLT e idempotencia con Kafka embebido, republicación periódica), respuesta por token (caducidad, uso único, revocación), reprogramación de citas, cancelación por el paciente, ausencias y cierre del caso, archivo de calendario (formato iCalendar, conversión a UTC, plegado de líneas), imágenes y vídeos del catálogo (formato por contenido, límites, permisos, resumen y PDF), sesiones del paciente y adherencia, panel de indicadores (con KIE Server caído), correo del resumen, bloqueo de la evaluación física, publicación, resumen público/PDF/versiones, auditoría, salud, cliente REST de KIE Server (con respuestas capturadas de uno real), migraciones Flyway, HSTS, límites de intentos (bloqueo del login por usuario y por IP, 429 en las rutas públicas con token) protección de datos (cifrado en reposo, plazos de conservación también en los tópicos de Kafka, derechos de los pacientes y registro de accesos) y mensajes de los temporizadores del proceso (recordatorio de cita y tareas vencidas, también con Kafka embebido) |

Las migraciones Flyway se prueban aparte (`MigracionesTest` en cada app, sobre H2 en modo PostgreSQL): el
esquema que crean coincide con las entidades (Hibernate en modo `validate`), V1 se puede repetir y completa una
base de datos anterior a Flyway sin perder datos. El resto de pruebas recrea el esquema con Hibernate.

## Verificación E2E

### Cómo repetirla
Con la infraestructura y las dos apps en marcha, arranca el sumidero SMTP y apunta el correo de `app-web` a él
(`MAIL_HOST=127.0.0.1`, `MAIL_PORT=2525`, `MAIL_USERNAME`/`MAIL_PASSWORD` cualesquiera):
```bash
python scripts/e2e/smtp_sumidero.py 2525 correos.txt &      # guarda cada correo recibido en correos.txt
RESUMEN_API_KEY=<la de .env> python scripts/e2e/checklist_e2e.py correos.txt   # resume OK/FALLO
```
El script usa HTTP como un navegador (sesión por usuario y token CSRF), toma los enlaces de los correos
recibidos y consulta KIE Server por REST (como `wbadmin`) para comprobar estados de instancias y tareas.

**Con las aplicaciones en contenedores.** `scripts/e2e/docker-compose.e2e.yml` añade el sumidero a la red de
Compose y dirige a él el correo de `app-web`:
```bash
docker compose -f docker-compose.yml -f scripts/e2e/docker-compose.e2e.yml --profile apps up -d --build --wait
./scripts/deploy-kjar.sh
RESUMEN_API_KEY=<la de .env> python scripts/e2e/checklist_e2e.py scripts/e2e/salida/correos.txt
```
El workflow [`contenedores.yml`](.github/workflows/contenedores.yml) de GitHub Actions hace exactamente esto en
cada *push* a `main` y en cada *pull request*, en los dos modos de autenticación (`bd` y `oidc`): construye las
imágenes, levanta la pila, pasa `verificar-infra.sh`,
`deploy-kjar.sh`, `verificar-kie.sh` y `verificar-https.sh`, comprueba que app-web y resumen-api están sanas, no se ejecutan como
root y escriben logs ECS, y ejecuta el checklist. Los logs de todos los servicios y los correos capturados
quedan como artefacto de la ejecución.

Este workflow también se lanza a mano (`gh workflow run contenedores.yml --ref main`). Su artefacto se conserva 14
días, uno por modo (`logs-contenedores-bd` y `logs-contenedores-oidc`). Contiene:

- los logs de cada servicio;
- `correos.txt`, con los correos que recibió el sumidero SMTP;
- `capturas/`, con las pantallas del recorrido en el navegador.

```bash
gh run download <id de la ejecución> -n logs-contenedores-oidc -D salida-oidc
```

**Dependencias de Maven en la CI.** Maven Central limita a veces las descargas de los ejecutores de GitHub (429):

- Las dependencias se descargan una sola vez en el ejecutor, con `.github/maven-con-reintentos.sh`: hasta cuatro
  intentos con espera creciente, que alternan Maven Central y su espejo de Google (`.github/maven-espejo.xml`).
- El wrapper (`mvnw`) guarda la distribución de Maven en una carpeta que depende de la URL de descarga. Si un intento
  con el espejo sale bien, el script deja `MVNW_REPOURL` en `$GITHUB_ENV`: los pasos siguientes del job, que llaman a
  `mvnw` directamente, encuentran esa distribución y no la vuelven a pedir a Maven Central.
- `contenedores.yml` guarda ese repositorio en una caché propia, que solo cambia con los `pom.xml`.
- Las imágenes parten de él: la etapa `repositorio-maven` de los Dockerfile (un repositorio vacío) se sustituye por ese
  (`scripts/e2e/docker-compose.repositorio-maven.yml`). Construidas fuera de la CI, descargan sus dependencias como
  siempre.
- El espejo se identifica como `central`, para que lo que descarga quede anotado como de Maven Central. Si no,
  Maven no reutiliza esas dependencias dentro de las imágenes, que solo conocen Maven Central: las da por
  «present, but unavailable», no encuentra los metadatos de los plugins sin versión fija (los del empaquetado
  `kjar`) y vuelve a pedirlo todo.
- Por si la caché ya se guardó con otro identificador, los Dockerfile también hacen esto al copiar el repositorio:
  - borran las marcas de origen (`_remote.repositories`) y los restos de descargas fallidas (`*.lastUpdated`);
  - copian cada `maven-metadata-<espejo>.xml` como `maven-metadata-central.xml`.
- El wrapper de Maven de cada módulo usa la misma versión que las imágenes (3.9.11).

**Disco y permisos en la CI.**

- `contenedores.yml` empieza borrando herramientas preinstaladas que no usa (.NET, Android, GHC, CodeQL). Con las
  imágenes, los servicios y Chromium, el disco del ejecutor pasaba del 90 %, y a partir de ahí el ingestor de Loki
  rechaza las escrituras. El uso del disco queda en `ps.txt` del artefacto.
- Los workflows y los scripts llaman a `mvnw` y a los `.sh` con `sh` o `bash`. Así funcionan aunque una copia del
  repositorio haya perdido el bit de ejecución (ver *Problemas frecuentes*).

**En un navegador real (Playwright).** `scripts/e2e/navegador_e2e.py` recorre el proceso completo con Chromium sin
ventana, como cada usuario: `medico` inicia el caso y completa la evaluación médica con cita, el paciente la
confirma desde el enlace de su correo, `fisio1` completa la evaluación física y la prescripción, `fisio2` diseña y
publica el entrenamiento, y el paciente abre su resumen y registra una sesión. En modo `oidc` cada profesional
inicia sesión en la página de Keycloak. Guarda una captura de cada pantalla (`E2E_CAPTURAS`):
```bash
pip install playwright==1.64.0 && python -m playwright install chromium
# Por el proxy HTTPS (https://localhost, por defecto) o directamente: E2E_APP=http://localhost:9090
python scripts/e2e/navegador_e2e.py scripts/e2e/salida/correos.txt
```
En la CI se ejecuta después del checklist y de la verificación de la observabilidad, por el proxy HTTPS; las
capturas quedan en el artefacto de la ejecución (`capturas/`).

### Resultado del proceso completo con el plan de mejoras (GitHub Actions, 01/12/2026)
Contra `main` con las 20 mejoras del plan (commit `9cbfc2f`), desde un clon limpio. `contenedores.yml` puso en
contenedores KIE Server 7.73, Kafka 4.2.0, PostgreSQL 16.14, las dos apps, el proxy HTTPS, Keycloak (modo `oidc`)
y la pila de observabilidad. Hubo dos ejecuciones, la del *push* y otra lanzada a mano, y las dos dieron el mismo
resultado:

| Verificación | Modo `bd` | Modo `oidc` |
|---|---|---|
| Checklist E2E (`checklist_e2e.py`) | 96/96 | 96/96 |
| Observabilidad (`verificar-observabilidad.sh`) | correcta | correcta |
| Navegador real (`navegador_e2e.py`) | 8/8 | 8/8 |
| Bases de datos y copias (`verificar-bases-y-copias.sh`) | separadas y restaurables | separadas y restaurables |

El checklist recorre el proceso entero contra los servicios reales:
- **Seguridad:** inicio de sesión, CSRF, 403 entre áreas y límites de intentos (429).
- **Cita:** evaluación médica, correo de la cita con `cita.ics`, reprogramación (señal `SolicitudNuevaCita`) y
  confirmación.
- **Entrenamiento:** evaluación física, prescripción y diseño con los 8 ejercicios. Después, la publicación, el
  resumen y su PDF, las versiones en resumen-api y el correo del resumen.
- **Paciente:** registro de sesiones y adherencia.
- **Seguimientos:** fisioterapéutico y médico, por todas sus ramas hasta el fin del proceso.
- **Catálogo:** desactivar y reactivar ejercicios, imagen y vídeo.
- **Temporizadores:** recordatorio de cita y aviso de tareas vencidas.
- **Cancelación y ausencia:** con el cierre del caso.
- **Administración:** protección de datos (consulta, descarga en JSON, registro de accesos y supresión), panel de
  indicadores y salud.

En la misma versión, `tests.yml` pasó todas las pruebas: 21 de proceso-bpmn, 267 de app-web, 33 de resumen-api y
las 3 de la prueba de Apache KIE.

En el artefacto de cada modo:
- **Capturas:** muestran el recorrido completo del navegador.
- **`correos.txt`:** recoge 11 correos:
  - del checklist: la cita, la nueva propuesta tras la reprogramación, el recordatorio, el aviso de tareas vencidas
    al administrador y tres de plan disponible;
  - del recorrido en el navegador: la cita y el plan.
- **Logs de app-web y resumen-api:** no hay errores. Los dos únicos avisos son los 403 que provoca el propio
  checklist.

### Resultado con las mejoras (30/11/2026)
Mismo entorno nativo (jBPM 7.61 con Business Central y servidor gestionado, Kafka 4.2.0 KRaft, PostgreSQL 16.14
y sumidero SMTP), con las apps ejecutadas desde sus JAR (app-web con logs ECS) y `RESUMEN_API_KEY` definida.
La base de datos era la de la verificación de la versión inicial: `ddl-auto=update` añadió las tablas y columnas nuevas sin
errores y los registros anteriores siguieron funcionando. Resultado: **74/74 comprobaciones correctas**, las
46 del checklist original (adaptadas a CSRF) más las de las mejoras:

| Mejora | Comprobado contra los servicios reales | Resultado |
|---|---|---|
| 13.1 | `medico` con su prefijo no abre una tarea de `fisio1`; `fisio1` no abre una evaluación médica pendiente (403) | ✅ |
| 13.2 | POST sin token CSRF → 403; `resumen-api` sin `X-API-Key` → 401; el enlace sustituido → 410 | ✅ |
| 13.3 | Login de los cuatro perfiles con usuarios de PostgreSQL; páginas de usuarios, catálogo y auditoría | ✅ |
| 13.4 | «Solicitar nueva cita» → señal → tarea «Reprogramar cita» en KIE → nueva propuesta (variable `reprogramacionCita`) → correo con fecha, hora y observaciones → la evaluación física sigue oculta hasta confirmar la nueva cita | ✅ |
| 13.6 | Aviso de publicación y correo al paciente con el enlace al resumen | ✅ |
| 13.7 | PDF generado en el servidor; desactivar un ejercicio lo quita del diseño (7 de 8) y reactivarlo lo devuelve; la versión 1 avisa de la 2 y enlaza a ella | ✅ |
| 13.8 | `liveness` público; con `admin`, `db` y `kieServer` en UP; sin sesión, sin detalles; salud de `resumen-api` sin clave | ✅ |

Además, fuera del checklist:
- **13.5 con el broker real:** con el SMTP parado, la notificación pasó a `ERROR` tras 4 intentos (~10 s de
  *backoff*) y el evento quedó en `emails.DLT` con las cabeceras `kafka_dlt-*` y el JSON del evento de notificación. Al
  restaurar el SMTP, la tarea periódica la republicó (`republicaciones=1`) y el correo llegó (`ENVIADO`).
- **Business Central:** el proyecto con las mejoras importado con `import-business-central.sh` compila con
  *SUCCESS* y el diseñador dibuja el diagrama del proceso y, debajo, el subproceso de evento (borde discontinuo, inicio
  de señal no interrumpible, «Reprogramar cita» y fin), con las 7 importaciones de tipos de datos.
- **Logs:** todas las líneas de app-web fueron JSON ECS válido (`@timestamp`, `log.level`, `service.name`…).

### Resultado en contenedores (GitHub Actions, 01/12/2026)
El workflow `contenedores.yml` (runner `ubuntu-24.04`, Docker real) siguió el README desde un clon limpio:
- **Imágenes:** `prescripcion/app-web` y `prescripcion/resumen-api` se construyeron con Maven dentro de Docker (~1 min).
- **Pila:** `docker compose --profile apps up --wait` dejó **sanos** los seis contenedores (KIE Server y
  Business Central, Kafka, PostgreSQL, resumen-api, app-web y el sumidero SMTP); `verificar-infra.sh`:
  infraestructura lista.
- **Proceso:** `deploy-kjar.sh` (con los 14 tests del BPMN) dejó el contenedor KIE en `STARTED` y
  `verificar-kie.sh` confirmó que `medico` ve «Evaluación médica» y `fisio1` no.
- **Imágenes de las apps:** `HEALTHCHECK` en `healthy`, proceso con el usuario `app` (no root) y logs en JSON
  ECS 8.11.
- **Checklist E2E contra los contenedores: 74/74 comprobaciones correctas.**

### Resultado de la versión inicial (30/11/2026)
La máquina de desarrollo no tenía Docker, así que se reprodujo la infraestructura de forma nativa con las
mismas versiones: **jBPM server 7.61.0.Final** (la distribución WildFly 23 que contiene la imagen, sobre
OpenJDK 11, con los mismos `JAVA_OPTS` del `docker-compose.yml`), **Apache Kafka 4.2.0 en modo KRaft**,
**PostgreSQL 16.14** y el sumidero SMTP. Se hicieron dos recorridos completos:

1. Contenedor creado con las mismas llamadas REST de `deploy-kjar.sh` y apps sobre H2.
2. **Vía manual con Business Central** (paso 4 de la instalación): proyecto en MySpace, `scripts/import-business-central.sh`, *Build* y *Deploy*
   en Business Central (servidor gestionado `sample-server`) y apps sobre **PostgreSQL 16.14**. El esquema
   generado coincide con el modelo de datos previsto: cuatro tablas, única FK `ejercicio.tipo_ejercicio_id`, tokens `UNIQUE`
   y campos largos `text`.

En ambos, `scripts/verificar-kie.sh` terminó en verde y el checklist dio **46/46 comprobaciones correctas:**

| # | Checklist | Resultado |
|---|---|---|
| 1 | `medico` inicia y completa la evaluación con «Necesita revisión» → evento en el tópico `emails` (JSON del evento de notificación) → correo recibido → `email_envio` en `ENVIADO`. Sin revisión, la instancia termina | ✅ |
| 2 | Antes de confirmar, `fisio1` no ve la evaluación física y su URL directa redirige al listado | ✅ |
| 3 | «Confirmar cita» sin login → mensaje → `fisio1` ve la tarea (`CONFIRMADO`); token no válido → 404 | ✅ |
| 4 | Evaluación física → prescripción → diseño (8 ejercicios activos) → publicar → `/entrenamiento/resumen/{token}` visible sin login; token inexistente → 404; `resumen-api` devuelve el resumen | ✅ |
| 5 | Seguimiento fisio sin médico ni cambio → nuevo seguimiento; con cambio → nueva prescripción (sin repetir la evaluación física) | ✅ |
| 6 | Seguimiento fisio con médico → seguimiento médico: continuar sin cambio → seguimiento fisio; con cambio → prescripción; no continuar → instancia finalizada | ✅ |
| 7 | Anónimo → `/login`; `medico` en `/fisio1` y en `/fisio1/tasks/{id}` → 403; `fisio1` en el POST de evaluación médica → 403 | ✅ |
| 8 | `admin` accede a las cuatro áreas, ve las siete categorías y abre tareas | ✅ |

También se comprobó la continuidad de datos en cada formulario, el logout y, con Edge en modo *headless*,
que **«Imprimir o guardar como PDF» genera un PDF limpio** (sin botones, navegación ni bloque de datos de prueba).
Los comandos del paso 5 de la instalación (`cp .env.example .env` y `./mvnw spring-boot:run` cargando `.env`) arrancan
ambas aplicaciones contra PostgreSQL 16.14 sin cambios, y el `bpmndi` reproduce la disposición prevista del diagrama.

**Vía Docker:** en la máquina de desarrollo no había Docker. El arranque con `docker compose`, la copia del kjar
con `docker compose exec` y los scripts de verificación se comprobaron después en GitHub Actions con las mejoras
(ver *Resultado en contenedores*). **Sin verificar:** el envío real por Gmail (se usó el sumidero SMTP).
Nota: con OpenJDK 11.0.33 Business Central no arranca (error de *errai marshalling*); con 11.0.13, de la época de
la imagen, funciona. La imagen Docker trae su propio JDK 11, así que no afecta a la instalación documentada.

### Hallazgos de la verificación con KIE Server real
- KIE Server **acepta `medico`, `fisio1`, `fisio2` y `admin` como propietarios potenciales aunque no existan
  en su realm** y el *bypass* de usuario funciona (cada usuario solo ve sus tareas): no hace falta
  `kie-add-users.sh`.
- KIE Server **también envuelve los enums** con su tipo (`{"es.prescripcionejercicio.NivelActividad": "MODERADO"}`): el cliente
  debe registrar todas las clases `es.prescripcionejercicio.*`, enums incluidos (corregido y cubierto con un test que usa la
  respuesta literal del servidor).
- Una tarea reclamada o en curso por un profesional deja de aparecer en el listado de los demás propietarios
  potenciales (incluido `admin`): es el comportamiento estándar de jBPM.
- Con KIE Server **gestionado** por Business Central, un contenedor creado directamente por REST
  (`deploy-kjar.sh`) no sobrevive a un reinicio de `kie`; el desplegado desde Business Central sí.
- El BPMN escrito a mano se compila sin errores en Business Central (*Build: SUCCESSFUL*) y **su diseñador lo
  abre y lo dibuja con la disposición prevista**, con las 7 variables y sus tipos, y en cada tarea su `TaskName`, sus
  actores y sus asignaciones de datos. La validación del diseñador termina con éxito.
- Con un navegador Chromium actual (Edge 158, modo *headless*), el cliente web de Business Central 7.61 muestra
  «Error del sistema» al terminar la validación (excepción en `CanvasValidationSuccessEvent`), y eso impide
  guardar desde el diseñador. Ocurre igual con un proceso mínimo inicio → fin, así que no depende de este BPMN.
  Si te ocurre, edita `proceso-bpmn/` y vuelve a ejecutar `scripts/import-business-central.sh`.
- **Señal concurrente con 7.61 (01/12/2026, al grabar la demostración):**
  - **Qué pasó:** con el recorrido automatizado a máxima velocidad, la señal `SolicitudNuevaCita` llegó a KIE
    Server 7.61 unos 2 s después de completarse la evaluación médica de la misma instancia. KIE Server falló con un
    conflicto de bloqueo optimista (`Row was updated or deleted by another transaction` sobre
    `ProcessInstanceInfo`). app-web reintentó la señal y el reintento fue bien.
  - **Consecuencia:** la instancia dejó de exponer como variables de proceso las salidas de las tareas siguientes,
    aunque el historial de variables sí las registraba. Así, «Subir entrenamiento» no encontraba el plan.
  - **Alcance:** no se reprodujo a ritmo humano (la grabación final), ni en otros ensayos, ni en la CI con 7.73.
    Si se repite, la instancia afectada se reconoce porque `GET …/processes/instances/{id}/variables` no devuelve
    las variables de las tareas ya completadas.

## Decisiones y desviaciones

- **Modelo compartido.** `app-web` depende del artefacto del kjar (`es.prescripcionejercicio:exercise-prescription`), así envía
  y recibe exactamente las mismas clases `es.prescripcionejercicio.*` que KIE Server. Hay que instalar el kjar antes de compilar
  `app-web` (lo hace `deploy-kjar.sh`).
- **Bytecode Java 11 en el kjar.** La imagen `quay.io/kiegroup/jbpm-server-full:7.73.0.Final` ejecuta WildFly 23 sobre
  OpenJDK 11; con bytecode 17 KIE Server no podría cargar las clases del kjar. Las apps usan Java 17.
- **Cliente REST propio de KIE Server** (`es.prescripcionejercicio.kie.ClienteKie`, sobre `RestClient` de Spring;
  desde la mejora 15 en lugar de `kie-server-client`, que necesitaba las API `javax.jms` y `javax.ws.rs`). Solo
  implementa las operaciones que usa app-web y habla JSON: los objetos del modelo viajan envueltos con su clase
  (`{"es.prescripcionejercicio.EvaluacionMedica": {...}}`) para que KIE Server los guarde tipados; al leerlos llegan
  igual, también los enums anidados, y las fechas como `{"java.util.Date": milisegundos}`. El usuario de cada
  operación va en el parámetro `user` (modo bd, con `bypass.auth.user=true` en el servidor); en modo oidc KIE Server
  lo ignora y usa la identidad del token. Cualquier respuesta que no sea 2xx se convierte en `KieException` con su
  código HTTP (sin código si no hay conexión). Crear el cliente no consulta al servidor: app-web arranca aunque KIE
  Server aún no esté listo.
- **`-Djboss.as.management.blocking.timeout=1800`** en `JAVA_OPTS` del contenedor `kie`: los 300 s por defecto de
  WildFly no bastaron para desplegar Business Central en la verificación (y pueden no bastar con la imagen
  emulada en Apple Silicon).
- **Nombres de tarea.** KIE Server expone como nombre de la tarea el nombre visible del nodo («Evaluación
  médica») y como `formName` el `TaskName` técnico; la app acepta ambos (enum `TipoTarea`).
- **`admin` como propietario potencial** de todas las tareas, para el rol de supervisión.
- **Rutas POST** (`/{perfil}/tasks/{id}/evaluacion-medica`, …): la especificación original no las concreta. Exigen a la vez el
  rol del prefijo y el del tipo de formulario.
- **Evaluación física sin cita confirmada:** el acceso directo redirige al listado con un mensaje.
- **Validación en servidor** de los datos que luego exige `resumen-api` (nombre, apellidos y email del paciente;
  duración y frecuencia; nombre del plan): si no, un valor aceptado por el HTML (p. ej., solo espacios) bloquearía
  la publicación cuando ya no se puede corregir. El formulario se vuelve a mostrar con el motivo.
- **Errores de KIE Server:** 404 si la tarea no existe, 409 si rechaza la operación en el estado actual (p. ej.,
  reenviar un formulario ya completado) y 503 solo si no responde. «Publicar» comprueba antes que la tarea siga
  en curso y desactiva el botón tras el primer clic, para no crear resúmenes duplicados.
- **Prescripción y diseño en iteraciones posteriores** parten de los valores vigentes (más cómodo al cambiar
  la prescripción); los seguimientos se rellenan desde cero.
- **Kafka:** `ErrorHandlingDeserializer` (un mensaje corrupto no bloquea el consumidor) y `max.block.ms=5000`
  (si Kafka no está disponible, la evaluación médica se completa igualmente y la notificación queda en ERROR).
- **Notificaciones con actualización parcial** (`@DynamicUpdate` en `EmailEnvio`):
  - **El riesgo:** el consumidor de Kafka marca el envío justo después de entregar el correo, y el paciente puede
    responder desde ese mismo correo a la vez. Guardando la fila completa, la transacción que terminaba la última
    devolvía a la otra columna su valor anterior: la respuesta volvía a «pendiente», o el envío se perdía.
  - **Cómo se vio:** en la CI, el checklist, que responde en cuanto llega el correo.
  - **La solución:** cada operación escribe solo sus columnas. `ConcurrenciaNotificacionTest` reproduce los dos
    órdenes.
- **resumen-api:** `fechaCreacion` se guarda con precisión de microsegundos (la de PostgreSQL) para que el 201
  y el GET devuelvan la misma fecha.
- **Enumeraciones** con los valores definidos para el prototipo; se guardan como texto (nombre del enum).
- **Versiones:** todas las imágenes y dependencias existen con la etiqueta exacta (`quay.io/kiegroup/jbpm-server-full:7.73.0.Final`,
  `apache/kafka:4.2.0`, `postgres:16.14`, Spring Boot 4.2.0). El broker de los tests es el embebido de
  spring-kafka-test (Kafka 4.4.0, KRaft).
- **jBPM 7.73 desde quay.io.** La especificación original usa 7.61, la última versión publicada en Docker Hub (`jboss/`). El
  proyecto pasó a 7.73.0.Final, la última con imagen oficial (`quay.io/kiegroup`; 7.74.1 no la tiene), con la
  misma base (WildFly 23 sobre OpenJDK 11). Las verificaciones nativas de este README se hicieron con 7.61;
  la de contenedores se repite en cada *push*.
- **Diagrama con las mejoras:** el `bpmndi` mantiene la disposición original del diagrama y añade debajo el subproceso
  de reprogramación (mejora 13.4). La mejora 9 añade una tarea de script al inicio («Configurar plazos») y los
  temporizadores de borde con sus mensajes, sin cambiar los caminos del proceso. La 10 añade en el subproceso la
  pasarela «¿Cerrar el caso?» y un fin «terminate» con alcance de proceso.

## Mejoras implementadas

Un commit por mejora, incorporadas a `main` con el *pull request* #1.

| Nº | Mejora | Cómo |
|---|---|---|
| 13.1 | Propiedad de cada tarea | En GET y en cada POST se lee la tarea con sus asignaciones: solo la abre o completa su propietario actual o, si nadie la ha reclamado, un propietario potencial. Si no, 403 (aunque el prefijo de la ruta sea el suyo) y evento de auditoría |
| 13.2 | CSRF, enlaces y auditoría | CSRF activo en todos los formularios. Enlaces de cita de un solo uso que caducan (`CITA_TOKEN_DIAS`) y se revocan al enviar otra propuesta (410). Enlaces del resumen con caducidad (`RESUMEN_TOKEN_DIAS`) y revocación por el administrador. `resumen-api` exige `X-API-Key` (`RESUMEN_API_KEY`). Tabla `evento_auditoria` y página `/admin/auditoria` |
| 13.3 | Usuarios en BD | Tabla `usuario` (BCrypt, rol, activo); usuarios iniciales desde `.env`; gestión en `/admin/usuarios` |
| 13.4 | Reprogramación de citas | Subproceso de evento **no interrumpible** en el BPMN (señal `SolicitudNuevaCita`) con la tarea «Reprogramar cita» (`fisio1`, `admin`) y la variable `reprogramacionCita`. app-web envía la señal una sola vez por solicitud (reserva atómica; si KIE no responde, se reintenta). Al completar la tarea se revocan los enlaces anteriores y se notifica la nueva fecha. El flujo principal sigue esperando en la evaluación física |
| 13.5 | Kafka robusto | Consumidor idempotente (ignora notificaciones ya enviadas o revocadas), reintentos con *backoff* exponencial (`KAFKA_REINTENTOS`), tópico `emails.DLT` al agotarlos y republicación periódica de las notificaciones en `ERROR` (`NOTIFICACIONES_*`). El formato del evento no cambia |
| 13.6 | Enlace del resumen por correo | Tras publicar, notificación de tipo `RESUMEN` por el mismo canal (Kafka + SMTP, con sus reintentos). No cuenta como respuesta a la cita |
| 13.7 | PDF, versiones y catálogo | PDF del resumen generado en el servidor (OpenPDF); cada publicación de una instancia es una versión nueva y las antiguas enlazan a la vigente; `/admin/catalogo` para tipos y ejercicios |
| 13.8 | Contenedores y monitorización | Dockerfiles multietapa y perfil `apps` en Compose; Actuator (`/actuator/health`, `liveness`, `readiness`, `info`) con un indicador del contenedor de KIE Server; logs JSON (ECS) en Docker |

Decisiones de compatibilidad: las columnas nuevas admiten `null` en los registros anteriores (p. ej.,
`email_envio.tipo` nulo = cita, `resumen_entrenamiento.version` nula = 1).

## Esquema de la base de datos (Flyway)

Cada app gestiona sus tablas con migraciones Flyway versionadas (`src/main/resources/db/migration`) y Hibernate
solo comprueba al arrancar que el esquema coincide con las entidades (`ddl-auto=validate`). Antes se usaba
`ddl-auto=update`, que no permite, por ejemplo, añadir un valor a un enum ya guardado (no modifica las
restricciones `CHECK`).

- **Historial propio por app** (`flyway_historial_app_web`, `flyway_historial_resumen_api`). Hasta la mejora 19
  las dos apps compartían la base de datos `prescripcion`; ahora cada una tiene la suya (ver *Bases de datos y
  copias de seguridad*) y el historial de resumen-api se mueve con su tabla.
- **V1 idempotente.** Reproduce el esquema que creaba Hibernate, con los mismos nombres de restricciones, y solo
  crea lo que falta. Con `baseline-on-migrate` y versión base 0, Flyway la aplica también sobre un esquema no
  vacío. Por eso sirve para una base de datos vacía, para una anterior a Flyway con las mejoras y para una de la
  versión inicial, a la que añade las tablas y columnas de las mejoras sin tocar los datos. Las cuatro
  situaciones (también arrancando las apps en cualquier orden) se comprobaron con PostgreSQL 16 y el esquema
  resultante fue idéntico al original.
- **Cambios futuros del esquema:** un fichero nuevo `V{n}__descripcion.sql` en la app dueña de la tabla. No se
  edita una migración ya aplicada: Flyway lo detecta (suma de control) y la app no arranca.

## Mejoras posteriores (plan del 01/12/2026)

Un commit por punto, directamente en `main` y verificado por la CI.

| # | Mejora | Qué cambia |
|---|---|---|
| 1 | Tests en CI y alertas de dependencias | `tests.yml` ejecuta los tests de los tres módulos en cada *push* y *pull request*. Las alertas de Dependabot avisan de vulnerabilidades; sus PR automáticos no se usan |
| 2 | Spring Boot 3.5.16 | Desde 3.4.10, que ya no recibe correcciones. Sin cambios de código |
| 3 | jBPM 7.73 | Motor, cliente e imagen `quay.io/kiegroup/jbpm-server-full:7.73.0.Final` (ver *Desviaciones*) |
| 4 | Migraciones Flyway | Esquema versionado y `ddl-auto=validate` (ver *Esquema de la base de datos*) |
| 5 | HTTPS | Proxy Caddy en el perfil «apps», cabeceras `X-Forwarded-*` en app-web, HSTS en dominios reales y puertos directos solo en `127.0.0.1` (ver el paso 5 de la instalación) |
| 6 | Límites de intentos | El login de un usuario se bloquea tras `LOGIN_MAX_FALLOS` fallos (5), y el de una IP tras `LOGIN_MAX_FALLOS_IP` (20), durante `LOGIN_BLOQUEO_MINUTOS` (15): se rechaza sin comprobar la contraseña. Las rutas públicas con token (`/respuesta/**`, `/entrenamiento/resumen/**`) admiten `PUBLICO_MAX_PETICIONES_MINUTO` (30) peticiones por IP y minuto; después, 429 con `Retry-After`. Bloqueos y excesos quedan en la auditoría (`LOGIN_BLOQUEADO`, `LIMITE_PETICIONES`), sin el token |
| 7 | Keycloak | Modo `oidc`: login con Keycloak y KIE Server con el token de cada usuario, sin `wbadmin` ni `bypass.auth.user` (ver *Autenticación con Keycloak*) |
| 8 | Protección de datos (RGPD) | Cifrado en reposo de los datos personales, plazos de conservación con borrado diario, derechos de acceso, portabilidad y supresión en `/admin/privacidad` y registro de accesos por paciente (ver *Protección de datos*) |
| 9 | Temporizadores en el BPMN | Recordatorio automático de la cita sin respuesta y aviso al administrador de las tareas vencidas: temporizadores no interrumpibles que lanzan mensajes, publicados en Kafka por la extensión de KIE Server y atendidos por app-web (ver *Temporizadores del proceso*) |
| 10 | Cancelación de citas y ausencias | Tercer enlace en el correo para cancelar la cita, ausencia registrada por `fisio1` en la evaluación física y cierre del caso desde «Reprogramar cita» (fin «terminate» del proceso). Las tres situaciones abren la reprogramación con su motivo (migración V6) |
| 11 | Archivo de calendario | Fecha opcional de la cita en la evaluación médica. Los correos de cita con fecha llevan `cita.ics` (iCalendar, UID fijo por proceso y `SEQUENCE` por propuesta), que también se descarga al confirmar (`/respuesta/cita.ics`) |
| 12 | Imágenes y vídeos de los ejercicios | Imagen (PNG, JPEG o WebP, reconocida por su contenido; tabla `ejercicio_imagen`, migración V7) y enlace https al vídeo de cada ejercicio, gestionados en `/admin/catalogo`. Se ven en el resumen del paciente, en su PDF y en el diseño del entrenamiento. La imagen es pública y se guarda en caché (`/catalogo/ejercicios/{id}/imagen?v=N`) |
| 13 | Adherencia al entrenamiento | El paciente registra cada sesión desde el enlace de su resumen (fecha, dolor, esfuerzo y comentario cifrado; tabla `sesion_entrenamiento`, migración V8). El seguimiento fisioterapéutico muestra las sesiones hechas frente a las previstas y rellena la adherencia (%). Incluidas en la protección de datos |
| 14 | Panel de indicadores | `/admin/indicadores`: casos abiertos y tareas pendientes por tipo (antigüedad y vencidas) de KIE Server, tiempo medio por tarea con una consulta avanzada de KIE Server (`AuditTaskImpl`), y citas y sesiones de app-web. Si KIE Server no responde, el resto del panel se muestra igual |
| 15 | Cliente REST propio de KIE Server | `ClienteKie` sustituye a `kie-server-client` y a las API `javax` que necesitaba en Spring Boot 3. Comprobado contra un KIE Server real; los tests usan sus respuestas capturadas (ver *Decisiones y desviaciones*) |
| 16 | Spring Boot 4.2.0 | Las dos apps pasan a Spring Boot 4.2 (Spring Framework 7.1, Spring Security 7.2, Hibernate 7.4, Spring Kafka 4.2, Flyway 12): starters modulares, Jackson 3 (`tools.jackson`), serializadores `JacksonJson*` de Kafka y `RestTestClient` en las pruebas de resumen-api. Las redirecciones al login son relativas (`Location: /login`) |
| 17 | Observabilidad | Métricas (Prometheus: app-web, resumen-api y el motor de KIE Server), trazas (OpenTelemetry → Tempo, también a través de Kafka), logs ECS centralizados (Alloy → Loki) y un panel de Grafana, en el perfil «observabilidad» (ver *Observabilidad*) |
| 18 | Pruebas más realistas | `ContenedoresTest` contra PostgreSQL 16.14 y Kafka 4.2.0 en contenedores (Testcontainers) y recorrido completo del proceso en un navegador real (Playwright), en la CI en los dos modos (ver *Pruebas automatizadas* y *Verificación E2E*) |
| 19 | Base de datos propia de resumen-api y copias de seguridad | `resumenes`, con su propio usuario sin acceso a la de app-web; en una instalación anterior sus datos se mueven solos. Copias diarias de las dos bases de datos con conservación y restauración comprobada (ver *Bases de datos y copias de seguridad*) |
| 20 | Estudio de Apache KIE | Evaluación, no migración: el BPMN del proyecto funciona en Apache KIE 10.2 con tres cambios (uno por un fallo del generador de código), pero el paso supondría rediseñar el servicio de procesos y su integración con app-web. Recomendación: seguir con jBPM 7.73 (ver [`estudios/apache-kie`](estudios/apache-kie/README.md); su prueba se ejecuta en la CI). El fallo del generador está notificado en [apache/incubator-kie-issues#2429](https://github.com/apache/incubator-kie-issues/issues/2429) |

## Autenticación con Keycloak (modo oidc)

Con `SEGURIDAD_MODO=oidc`, la identidad de los profesionales la gestiona Keycloak y llega hasta KIE Server: cada
tarea se consulta, reclama y completa con el token del propio usuario, sin la cuenta técnica `wbadmin` ni el
parámetro `userId` (`bypass.auth.user=false`). El modo por defecto (`bd`) no cambia.

```bash
# .env: SEGURIDAD_MODO=oidc, COMPOSE_PROFILES=apps,keycloak y secretos propios en
# KEYCLOAK_ADMIN_PASSWORD, APP_WEB_CLIENT_SECRET y KIE_CLIENT_SECRET
docker compose up -d --build
./scripts/deploy-kjar.sh
./scripts/verificar-kie.sh        # medico ve su tarea con su token; fisio1 no, ni con ?user=medico
```

- **Login.** <https://localhost> redirige a la página de Keycloak (servida por el proxy en `/auth`). Los usuarios
  `medico`, `fisio1`, `fisio2` y `admin`, sus contraseñas (las de `.env`) y sus roles vienen del realm
  `prescripcion` (`keycloak/realm-prescripcion.json`), que también limita los intentos fallidos. Al cerrar la
  sesión se cierra también la de Keycloak. La consola de administración está en <http://localhost:8180/auth/admin>
  y la página de usuarios de app-web remite a ella.
- **KIE Server** (`kie/Dockerfile`, `kie/arranque.sh`): la imagen añade a la oficial el adaptador de Keycloak para
  WildFly 23. En modo oidc protege `kie-server.war` con Keycloak (tokens, o basic validado contra Keycloak, que usa
  Business Central) y fija `bypass.auth.user=false`; los scripts usan el token de `wbadmin`. El adaptador habla con
  Keycloak por la red interna. Business Central conserva su login.
- **Llamadas de app-web a KIE Server**: con el token del usuario de la petición (renovado si caduca) o, si no hay
  usuario (respuesta del paciente, tareas programadas, Kafka), con la cuenta de servicio de app-web.
- **Emisor de los tokens.** Keycloak arranca con su URL pública fija (`--hostname=https://<DOMINIO>/auth`), que es
  el emisor de todos los tokens. El navegador llega a él por el proxy; app-web le habla por la red interna
  (`http://keycloak:8080/auth`, admitido con `--hostname-backchannel-dynamic`) y los scripts del equipo por
  `http://localhost:8180/auth`.
- **Verificación:** el checklist E2E completo con Keycloak y KIE Server reales sin `bypass` (75/75) y, en la CI, el
  workflow de contenedores en los dos modos.

## Protección de datos (RGPD)

- **Cifrado en reposo** (AES-256-GCM, IV aleatorio por valor): en app-web, nombre, apellidos, email y
  observaciones de cada notificación; en resumen-api, los datos del paciente y el plan publicado. La clave es
  `DATOS_CLAVE` (32 bytes en Base64: `openssl rand -base64 32`); la de `.env.example` es solo de ejemplo. Sin clave
  válida las apps no arrancan, y si se pierde los datos cifrados dejan de poder leerse. Una huella del email
  (HMAC-SHA256 con una clave derivada) permite localizar los datos de un paciente sin descifrarlos. Al actualizar,
  las migraciones V2 y V3 cifran los datos ya guardados (comprobado con PostgreSQL 16 sobre una copia de la base de
  datos existente: ningún dato quedó sin cifrar).
- **Plazos de conservación**, aplicados cada día de madrugada (`RETENCION_CRON=-` los desactiva):
  - app-web borra las notificaciones sin actividad (creación, envío ni respuesta) desde hace
    `RETENCION_NOTIFICACIONES_DIAS` (365) cuyo proceso ya terminó en KIE Server. Las de un proceso en curso se
    conservan, y si KIE Server no responde se reintenta al día siguiente.
  - app-web borra también los eventos de auditoría de más de `RETENCION_AUDITORIA_DIAS` (730). Cada borrado queda
    registrado en la auditoría (acción `RETENCION`).
  - resumen-api borra los resúmenes publicados hace más de `RETENCION_RESUMENES_DIAS` (1825).
  - Los mensajes de Kafka, que también llevan datos de contacto, se conservan `KAFKA_RETENCION_HORAS` (168), también
    en los tópicos ya creados.
- **Derechos de los pacientes** (`/admin/privacidad`, solo ADMIN):
  - Se busca a un paciente por su email, a través de la huella y sin descifrar nada. La página muestra sus
    notificaciones, sus resúmenes publicados y sus procesos, con su estado en KIE Server.
  - Desde ahí se descargan sus datos en JSON (derecho de acceso y portabilidad).
  - También se suprimen sus datos de contacto: se borran sus notificaciones y sus resúmenes, y sus enlaces dejan de
    funcionar. La supresión se rechaza mientras tenga procesos en curso, porque esos datos siguen siendo necesarios
    para sus citas y su resumen, y también si KIE Server o resumen-api no responden. Las evaluaciones clínicas se
    conservan en KIE Server como historia clínica.
  - El email viaja siempre por POST, nunca en URLs, y la auditoría guarda solo un prefijo de su huella. Sus
    mensajes en Kafka desaparecen al cumplirse `KAFKA_RETENCION_HORAS`.
  - Las sesiones de entrenamiento que registró (mejora 13) van en la descarga y se borran con la supresión. Su
    comentario se guarda cifrado y siguen el plazo de conservación de las notificaciones.
- **Registro de accesos por paciente:** cada evento de auditoría sobre los datos de un paciente guarda la instancia
  de su proceso (migración V4). Son el inicio del proceso, la apertura y finalización de tareas, los intentos de
  abrir tareas ajenas, la reprogramación, sus respuestas a la cita y las consultas y descargas en PDF de su resumen.
  `/admin/privacidad` muestra quién ha accedido a sus datos y la descarga en JSON lo incluye.
- **Fuera del alcance de la aplicación:** las evaluaciones clínicas (variables del proceso) las guarda KIE Server en
  su propia base de datos; en un despliegue real se protegerían con el cifrado del disco o de esa base de datos.

## Temporizadores del proceso

El BPMN tiene temporizadores de borde **no interrumpibles**: avisan sin detener la tarea. Cada uno lanza un
evento de mensaje, que la extensión de Kafka de KIE Server publica en Kafka como CloudEvent (con la instancia en
`source`). app-web lo consume. KIE Server nunca llama a app-web.

- **Recordatorio de cita** (`RecordatorioCita` → tópico `proceso.recordatorio-cita`):
  - Mientras la evaluación física está pendiente, se lanza cada `plazoRecordatorioCita` (por defecto `R2/P3D`: dos
    veces, cada 3 días).
  - app-web reenvía la última invitación, con sus mismos enlaces, si sigue sin respuesta y vigente y se entregó
    hace al menos `RECORDATORIO_MINIMO_HORAS` (24). Una propuesta recién reprogramada no se recuerda.
  - Queda en la auditoría (`RECORDATORIO_CITA`).
- **Tareas vencidas** (`TareaVencida` → tópico `proceso.tarea-vencida`):
  - Se vigilan la evaluación médica, la evaluación física, la prescripción, el diseño, la publicación y la
    reprogramación de la cita. Los seguimientos no, porque esperan semanas por diseño.
  - Si una de esas tareas sigue pendiente pasado `plazoTareaVencida` (`P5D`), app-web consulta en KIE Server qué
    tareas de la instancia están fuera de plazo y las registra en la auditoría (`TAREA_VENCIDA`, enlazada al
    proceso). El botón **Tareas vencidas** del área de administración las muestra.
  - También avisa por correo a `AVISOS_EMAIL_ADMIN`.
- **Plazos:**
  - Duraciones ISO 8601, en dos variables del proceso.
  - Si el proceso se inicia sin ellas, la tarea de script «Configurar plazos» toma los valores de KIE Server
    (`PLAZO_RECORDATORIO_CITA` y `PLAZO_TAREA_VENCIDA` de `.env`) o los fijos. El checklist E2E inicia una
    instancia con plazos de segundos para comprobar el recorrido completo.
- **Sin la extensión de Kafka** (KIE Server fuera de este Compose), el proceso funciona igual: el kjar registra en
  `kie-deployment-descriptor.xml` el handler «Send Task» y los mensajes simplemente no se publican.

## Observabilidad

Perfil «observabilidad» de Docker Compose, junto con el perfil «apps» (configuración en `observabilidad/`):

```bash
# .env: METRICAS_TOKEN y GRAFANA_ADMIN_PASSWORD propios, y TRAZAS_EXPORTAR=true
docker compose --profile apps --profile observabilidad up -d --build
# Grafana: http://localhost:3000 (usuario admin), panel «Prescripción de ejercicio»
```

- **Métricas (Prometheus, cada 15 s):**
  - app-web y resumen-api publican `/actuator/prometheus`, que solo responde con la cabecera
    `Authorization: Bearer <METRICAS_TOKEN>` (sin token configurado, siempre 401). Incluye las métricas de Spring
    Boot (peticiones HTTP con histograma, llamadas de app-web a KIE Server y a resumen-api, Kafka, JVM, conexiones a
    la base de datos), todas con la etiqueta `application`.
  - Métricas del proceso en app-web:

    | Métrica | Etiquetas | Qué cuenta |
    |---|---|---|
    | `prescripcion_eventos_total` | `accion` | Cada evento de la auditoría: procesos iniciados, respuestas del paciente, citas reprogramadas, sesiones, tareas vencidas... |
    | `prescripcion_tareas_completadas_total` | `tarea` (TaskName) | Formularios completados |
    | `prescripcion_notificaciones_total` | `tipo`, `estado` | Correos enviados (`ENVIADO`) o fallidos tras los reintentos (`ERROR`) |
    | `prescripcion_notificaciones_pendientes` | `estado` | Notificaciones en `PENDIENTE` o `ERROR` en este momento |

  - Motor de procesos: extensión Prometheus de KIE Server (`-Dorg.kie.prometheus.server.ext.disabled=false`,
    `/kie-server/services/rest/metrics`, con la cuenta técnica): instancias iniciadas, completadas y en curso,
    tareas creadas y completadas, y su duración (`kie_server_*`).
- **Trazas (OpenTelemetry → Tempo):**
  - Con `TRAZAS_EXPORTAR=true`, cada petición genera una traza (muestreo `TRAZAS_MUESTREO`, 1.0 por defecto) que
    se exporta por OTLP a Tempo (`OTLP_TRAZAS_URL`; en contenedores, `http://tempo:4318/v1/traces`).
  - La traza sigue a las llamadas de app-web a KIE Server y a resumen-api (cabecera `traceparent`) y a los eventos
    por Kafka: la evaluación médica y el envío de su correo quedan en la misma traza.
  - Sin exportar (`false`, por defecto), el `traceId` y el `spanId` siguen en cada línea del log.
- **Logs (Alloy → Loki):** Alloy lee los logs de todos los contenedores de la pila (API de Docker, solo lectura) y
  los guarda en Loki con las etiquetas `servicio` y `contenedor`. De los logs ECS de las apps toma el nivel
  (etiqueta `nivel`) y el `traceId` (metadato estructurado). Conservación: 7 días en Loki, Tempo y Prometheus
  (Tempo guarda las trazas en la memoria del contenedor: se pierden al recrearlo).
- **Grafana:** orígenes de datos ya configurados y enlazados (de una línea de log a su traza, de un tramo de la
  traza a los logs del servicio, de un punto de la latencia a su traza) y el panel «Prescripción de ejercicio»:
  casos y tareas, tiempo por tarea en KIE Server, respuestas del paciente, correos, peticiones, latencia p95,
  errores 5xx, llamadas a KIE Server y resumen-api, memoria y los avisos y errores de los logs.
- **Verificación:** `scripts/e2e/verificar-observabilidad.sh`, después del checklist E2E (también en la CI, en los
  dos modos): token de `/actuator/prometheus`, objetivos de Prometheus, métricas del proceso y del motor, traza que
  cruza app-web y resumen-api y otra que sigue a un evento por Kafka, logs con `traceId` que existe en Tempo, y
  Grafana con sus orígenes de datos y el panel.

## Bases de datos y copias de seguridad

El servicio `postgres-admin` (imagen `postgres:16.14`, scripts en `postgres/`) arranca con la infraestructura:

- **Base de datos propia de resumen-api** (`RESUMEN_DB`, `resumenes`):
  - Su dueño es `RESUMEN_DB_USER`, un usuario sin privilegios de administrador (contraseña `RESUMEN_DB_PASSWORD`).
  - Solo el dueño de cada base de datos (y el administrador) puede conectarse a ella: resumen-api no entra en la
    de app-web (`POSTGRES_DB`) ni otros usuarios en la suya.
  - La prepara al arrancar y de forma idempotente (también aplica un cambio de contraseña de `.env`); resumen-api
    espera a que esté lista. Sus migraciones de Flyway crean la tabla.
  - **Desde una instalación anterior** (las dos apps en `prescripcion`), mueve `resumen_entrenamiento` y su
    historial de Flyway a la nueva base de datos en una transacción, comprueba que están todas las filas y solo
    entonces los borra de `prescripcion`. No hay que hacer nada a mano.
- **Copias de seguridad:**
  - `pg_dump` (formato personalizado, comprimido) de las dos bases de datos al arrancar y cada
    `COPIAS_INTERVALO_HORAS` (24), en una carpeta por fecha del volumen `copias-bd`. Se borran pasados
    `COPIAS_DIAS` (14). Cada copia se comprueba leyendo su índice.
  - Los datos personales van cifrados en las tablas y la clave (`DATOS_CLAVE`) no está en la base de datos: las
    copias tampoco la contienen. Guárdala aparte. Un paciente suprimido sigue en las copias hasta que caducan.

```bash
docker compose exec postgres-admin bash /postgres-admin/copia.sh    # copia inmediata
docker compose exec postgres-admin ls /copias                       # copias disponibles («ultima», la más reciente)
docker compose cp postgres-admin:/copias ./copias                   # llevarlas fuera del equipo
./scripts/restaurar-copia.sh resumenes                              # restaura la última copia de resumen-api
./scripts/restaurar-copia.sh prescripcion 20261201T030000Z          # restaura una copia concreta de app-web
./scripts/restaurar-copia.sh resumenes ultima prueba_restauracion   # en otra base de datos, para revisarla
```

`restaurar-copia.sh` detiene durante la restauración la app que usa esa base de datos (si está en un contenedor)
y la vuelve a arrancar. La verificación en contenedores (`scripts/e2e/verificar-bases-y-copias.sh`, también en la
CI) comprueba la separación y restaura la última copia de cada base de datos en otra nueva, con los mismos
recuentos que los datos en uso.

## Limitaciones

- Solo la evaluación física tiene cita (con recordatorio, cancelación y ausencias). Los seguimientos no tienen
  citas.
- HTTPS solo con el perfil «apps» (proxy Caddy). Ejecutadas con Maven, las apps sirven HTTP en `localhost`.
- Las copias de seguridad son de PostgreSQL. El estado de los procesos está en la base de datos H2 interna de KIE
  Server (imagen oficial): se conserva al reiniciar el contenedor, pero no al recrearlo, y no entra en las copias.
- app-web sigue conectándose con el usuario de `POSTGRES_USER`, que en la imagen oficial es administrador.
- En el modo por defecto (`bd`), usuarios en la base de datos propia y app-web usa la cuenta técnica `wbadmin`
  contra KIE Server con el `userId` del actor (con la comprobación de propiedad de la 13.1). El modo `oidc`
  lo resuelve con Keycloak.
- Modo `oidc`: Keycloak en modo desarrollo (base de datos interna, realm importado al arrancar), solo con las
  apps en contenedores y con el adaptador de Keycloak para WildFly 13.0.1, ya sin mantenimiento, el último
  compatible con jBPM 7.
- Una sola instancia de cada servicio, sin alta disponibilidad, también en la pila de observabilidad (Prometheus,
  Loki, Tempo y Grafana de un solo nodo).
- Los vídeos de los ejercicios son enlaces externos (https), no se alojan en la aplicación.
- Los límites de intentos se guardan en memoria: se pierden al reiniciar app-web y no se comparten entre
  instancias.
- Prototipo: no es una herramienta clínica ni toma decisiones médicas automáticas.

## Problemas frecuentes

- **KIE Server no responde:** espera a que termine de arrancar (`docker compose logs -f kie`, varios minutos).
- **`verificar-kie.sh` no encuentra la tarea para `medico`:** comprueba que `JAVA_OPTS` incluye
  `-Dorg.kie.server.bypass.auth.user=true` (`docker compose exec kie ps aux | grep bypass`). Si el
  `UserGroupCallback` del servidor exigiera usuarios existentes, ejecuta `./scripts/kie-add-users.sh` y
  después `./scripts/deploy-kjar.sh --sin-build`.
- **Tras reiniciar `kie` desaparece el contenedor del proceso:** vuelve a ejecutar `./scripts/deploy-kjar.sh --sin-build`
  (o despliégalo desde Business Central, que lo conserva como servidor gestionado). Tras `docker compose down`
  se pierde también el kjar copiado en el contenedor: `./scripts/deploy-kjar.sh` lo vuelve a copiar.
- **Business Central no deja crear el proyecto («Project's GAV … already exists»):** el kjar ya está en el
  repositorio Maven del contenedor (por ejemplo, porque se ejecutó antes `deploy-kjar.sh`). Elimina el contenedor
  KIE de ese despliegue y el artefacto del repositorio Maven del contenedor
  (`/opt/jboss/.m2/repository/es/prescripcionejercicio/exercise-prescription`) antes de crear el proyecto. Alternativa más drástica:
  `docker compose up -d --force-recreate kie` (se pierde todo lo guardado dentro del contenedor, también los
  proyectos de Business Central).
- **`app-web` tarda ~40 s en arrancar:** Kafka no está disponible y espera a que venza el intento de crear los
  tópicos `emails` y `emails.DLT`. La aplicación funciona igualmente: las notificaciones generadas mientras Kafka
  no esté disponible quedan en `ERROR` y la tarea periódica las vuelve a publicar (cada 5 minutos por defecto).
- **Una notificación acaba en `emails.DLT`:** el SMTP falló en todos los reintentos; el detalle está en
  `email_envio.error_detalle` y la tarea periódica la republica hasta `NOTIFICACIONES_MAX_REPUBLICACIONES` veces.
- **`/actuator/health` responde 503:** algún componente está caído (con sesión de `admin` se ve cuál; lo
  habitual es `kieServer` mientras KIE arranca o si el contenedor del kjar no está desplegado). La salud de
  Docker usa `/actuator/health/liveness`, que no depende de servicios externos.
- **La evaluación física no aparece:** el paciente aún no ha confirmado la cita (ver *Probar sin cuenta SMTP*).
- **Publicar entrenamiento da error:** `resumen-api` no está arrancado; la tarea sigue pendiente y puede
  reintentarse.
- **Una app no arranca con «DATOS_CLAVE debe ser una clave de 32 bytes»:** falta la clave de cifrado en `.env`
  (`DATOS_CLAVE=$(openssl rand -base64 32)`). Usa siempre la misma: con otra no se pueden leer los datos ya
  cifrados.
- **«Demasiados intentos fallidos» al iniciar sesión:** ese usuario, o tu IP, acumuló demasiados fallos.
  Espera `LOGIN_BLOQUEO_MINUTOS` (15 por defecto) o reinicia app-web, porque los contadores están en memoria.
- **429 «Demasiadas peticiones» en un enlace del paciente:** más de `PUBLICO_MAX_PETICIONES_MINUTO` peticiones
  por minuto desde la misma IP. Basta esperar los segundos que indica la página.
- **Una app no arranca con `Schema-validation: missing column…`:** el esquema no coincide con las entidades
  (falta una migración o se modificó la base de datos a mano). Con `Migration checksum mismatch`, se editó una
  migración ya aplicada: restáurala y crea una nueva `V{n}` (ver *Esquema de la base de datos*).
- **`Permission denied` al ejecutar `./mvnw` o un script en Linux o macOS:** la copia del repositorio perdió el bit
  de ejecución. Pasa, por ejemplo, al crearla en Windows con `git init` y `git add`, porque Git en Windows no lo
  detecta (`core.filemode=false`). Desde Git Bash, en esa copia:
  ```bash
  git update-index --chmod=+x $(git ls-files '*.sh' '*mvnw')
  git commit -m "Bit de ejecución de mvnw y de los scripts"
  ```
  Mientras tanto, `sh ./mvnw …` y `bash scripts/….sh` funcionan igual.
