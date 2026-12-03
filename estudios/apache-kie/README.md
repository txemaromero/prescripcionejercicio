# Estudio: Apache KIE como sucesor de jBPM 7

Mejora 20 (01/12/2026). Evaluación, no migración: qué supondría llevar el proceso de prescripción de ejercicio de
jBPM 7.73 (KIE Server y Business Central) a Apache KIE 10.2, comprobado con el BPMN real del proyecto en
[`prueba/`](prueba).

## Conclusión

- **No conviene migrar ahora.** Apache KIE no es una versión nueva de lo que usa el proyecto, sino otra
  arquitectura: no tiene KIE Server ni Business Central. El proceso se compila como código dentro de un servicio
  Spring Boot 3.5 o Quarkus. Pasar a ella es rediseñar el componente de procesos y buena parte de su integración
  con app-web, no actualizar una dependencia.
- **El BPMN sí se aprovecha.** Con tres cambios pequeños, el motor de Apache KIE 10.2 ejecuta el proceso. Lo
  comprueban tres pruebas: tareas con sus propietarios, tarea de script, temporizadores no interrumpibles que
  publican CloudEvents en Kafka, señal con subproceso de evento y cierre del caso. Uno de los cambios esquiva un
  fallo del generador de código: el fin «terminate» con `scope="process"` no termina el proceso.
- **Lo costoso está alrededor del motor:**
  - identificadores de instancia UUID en lugar de números (tablas de las dos apps);
  - otra API de tareas y de consultas: sin las consultas SQL avanzadas del panel de indicadores;
  - temporizadores persistentes, que en Spring Boot necesitan un Jobs Service aparte;
  - un proyecto todavía en incubación.
- **Lo que ya está preparado:** el cliente REST propio de app-web (`ClienteKie`, mejora 15) concentra en un solo
  sitio la API del motor.

## Apache KIE hoy

- **Proyecto:** en incubación en la Apache Software Foundation desde el 13/01/2023, sin graduar a 01/12/2026.
  Reúne Drools, jBPM, OptaPlanner, Kogito y las herramientas KIE Tools.
- **Versiones:** 10.0.0 (diciembre de 2024), 10.1.0 (julio de 2025) y 10.2.0 (29/04/2026, la que se prueba aquí).
- **Ejecución:** el motor de jBPM corre dentro de Kogito, sobre Quarkus 3.27.2 (el recomendado) o Spring Boot
  3.5.10. La documentación pide JDK 17 y la versión 10.2 añade soporte de Java 21.
- **Sin KIE Server ni Business Central.** La historia del proyecto lo resume así: el modelado pasa a KIE Tools y
  la ejecución a Kogito, que sustituyen a Business Central y a KIE Server. La línea 7.x sigue fuera de Apache KIE:
  su última versión es 7.74.1.Final y la última con imagen oficial, 7.73.0.Final (mejora 3).
- **Modelado:** la versión 10.2 trae un editor BPMN nuevo y elimina los editores clásicos (GWT). Se usa en la
  extensión de VS Code «Apache KIE Kogito Bundle» y en KIE Sandbox (en línea).
- **Servicios auxiliares:**
  - Data Index, consultas GraphQL sobre instancias y tareas; en la 10.2, persistencia también para Spring Boot.
  - Jobs Service, temporizadores persistentes.
  - Management Console y Task Console.
  - Process Instance Migration, ahora como complemento independiente.
  - Trazas con OpenTelemetry.
  - Una API de tareas protegida (OAuth2 *token exchange*).
- **La «arquitectura compacta»**, con Data Index y Jobs Service dentro del propio servicio y sin eventos entre
  ellos, solo está documentada para Quarkus. En Spring Boot, el Jobs Service se despliega aparte.

## Prueba con el BPMN del proyecto

[`prueba/`](prueba) es una aplicación Spring Boot 3.5.10 con el motor de Apache KIE 10.2.0
(`jbpm-spring-boot-starter`) y el complemento de mensajería con Kafka:

- **Objetos de datos:** compila los de `proceso-bpmn` sin copiarlos.
- **BPMN:** usa una copia adaptada que genera [`prueba/adaptar_bpmn.py`](prueba/adaptar_bpmn.py). El original no
  se toca.
- **Mensajes:** los temporizadores publican en los mismos tópicos de Kafka que la extensión de KIE Server
  (`proceso.recordatorio-cita` y `proceso.tarea-vencida`).

```bash
python estudios/apache-kie/prueba/adaptar_bpmn.py
./estudios/apache-kie/prueba/mvnw -f estudios/apache-kie/prueba test   # 3 tests, con un Kafka embebido
```

### Lo que hubo que cambiar en el BPMN

| # | Elemento | En jBPM 7.73 | En Apache KIE 10.2 | Cambio en la copia |
|---|---|---|---|---|
| 1 | Eventos de mensaje lanzados (recordatorio de cita, tarea vencida) | Sin contenido | El generador falla con `NullPointerException` en `AbstractNodeVisitor.buildProducerAction`: necesita una variable del proceso como dato del mensaje | Cada evento envía su plazo (`String`) |
| 2 | Señal `SolicitudNuevaCita` (definida con `<signal id name>`) | Válida | `Signal Trigger information is not complete`: toma el nombre de la señal de `structureRef` | Sin el elemento `<signal>`; `signalRef` con el nombre. **Ya aplicado en el BPMN del proyecto**: jBPM 7 lo admite (sus 21 pruebas, también las de la señal, y el E2E siguen en verde) |
| 3 | Fin «terminate» con `scope="process"` dentro del subproceso de evento (cierre del caso) | Termina el proceso | Solo termina el subproceso: el analizador lee el atributo (`EndEventHandler`), pero el generador de código no lo traslada (`EndNodeVisitor` solo emite `terminate(true)`). Notificado: [apache/incubator-kie-issues#2429](https://github.com/apache/incubator-kie-issues/issues/2429) | El cierre lanza la señal `CerrarCaso`, que inicia un subproceso de evento interruptor |

Además, cada canal de salida se configura en `application.properties` al compilar
(`kogito.addon.cloudevents.kafka.kogito_outgoing_stream.<mensaje>=<tópico>`): sin canal, el generador no crea el
productor y la compilación falla.

### Lo que se comprobó

| Comportamiento | Resultado |
|---|---|
| Tarea de script en Java (`kcontext`, `System.getProperty`): plazos por defecto | Igual que en jBPM 7 |
| Tareas de usuario con propietarios potenciales del BPMN (`medico` ve la evaluación médica; `fisio1`, no) | Igual |
| Pasarelas exclusivas con condiciones en Java; fin del proceso sin revisión de fisioterapia | Igual (instancia completada) |
| Señal → subproceso de evento no interrumpible: aparece «Reprogramar cita» y la evaluación física sigue pendiente | Igual (con el cambio 2) |
| Cierre del caso desde «Reprogramar cita»: se cancela la evaluación física pendiente | Con el cambio 3. La instancia queda **abortada (3)**, no completada (2) |
| Temporizador de borde no interrumpible con la expresión `#{plazoTareaVencida}` | Igual: salta y la tarea sigue pendiente |
| Mensaje del temporizador en Kafka | CloudEvent en el tópico configurado, con otro formato (abajo) |
| Identificador de la instancia | **UUID** (`8a5b6288-…`), no un número |

Mensaje publicado por Apache KIE 10.2. KIE Server 7 pone la instancia al final de `source`
(`/process/{proceso}/{instancia}`, que es lo que lee app-web):

```json
{"specversion":"1.0","source":"/process/exercise-prescription.PrescripcionEjercicio","type":"TareaVencida",
 "kogitoprocinstanceid":"91ef95d6-2849-40fa-b58c-992b22d0c255","kogitoprocid":"exercise-prescription.PrescripcionEjercicio",
 "kogitoprocist":"Active","data":"PT2S", ...}
```

API REST que genera Apache KIE para el proceso, en lugar de la de KIE Server:

- **Instancias y tareas del proceso:** `POST /exercise-prescription.PrescripcionEjercicio` inicia una instancia,
  `GET …/{id}` la consulta y `POST …/{id}/{señal}` envía una señal. Cada tarea tiene sus rutas
  (`/{id}/{TaskName}/{taskId}`, con fases y esquema JSON).
- **Tareas en general:** `/usertasks/instance`, con listado por usuario y grupo, transiciones, comentarios y
  adjuntos.

## Qué cambiaría en el proyecto

| Pieza | Hoy (jBPM 7.73) | Con Apache KIE 10.2 |
|---|---|---|
| Motor | KIE Server en WildFly (imagen `kie`) con el kjar desplegado | Servicio propio (Spring Boot 3.5 o Quarkus) con el BPMN compilado. Desplegar el proceso es construir y desplegar ese servicio; el kjar y `deploy-kjar.sh` desaparecen |
| Modelado | Business Central (y el BPMN en el repositorio) | VS Code o KIE Sandbox, sobre el BPMN del repositorio |
| Versión de Spring Boot | app-web y resumen-api en Spring Boot 4.2 | El motor está en Spring Boot 3.5 y Jackson 2: no puede ir dentro de app-web, solo como servicio aparte (igual que hoy KIE Server) |
| Cliente en app-web | `ClienteKie` contra la API de KIE Server | Otro `ClienteKie` contra la API generada y `/usertasks`: estados y transiciones de tarea distintos (ciclo de vida WS-HumanTask) |
| Identificador de instancia | `Long` en app-web, en `email_envio`, `evento_auditoria` y `sesion_entrenamiento`, y en `resumen_entrenamiento` (resumen-api) | `String` (UUID): migraciones de Flyway en las dos apps, rutas y enlaces |
| Mensajes de los temporizadores | Extensión de Kafka de KIE Server; la instancia, en `source` | Complemento de mensajería con los tópicos en `application.properties`; `EventosProcesoConsumer` debe leer `kogitoprocinstanceid` |
| Panel de indicadores | Consultas avanzadas de KIE Server (SQL sobre `AuditTaskImpl`) | Data Index (GraphQL) o datos de auditoría: hay que rehacer la consulta de tiempos por tarea |
| Persistencia del motor | H2 interna del contenedor de KIE Server (fuera de las copias, ver *Limitaciones* del README) | Complemento JDBC con PostgreSQL: podría ser una base de datos más de `postgres-admin`, con sus copias (mejora 19). Es una ventaja |
| Temporizadores persistentes | En el propio KIE Server | Jobs Service: en Spring Boot, un servicio más (sin él, en memoria y se pierden al reiniciar); colocado en el motor solo con Quarkus |
| Seguridad | Modo `bd` (wbadmin + `?user=`) y modo `oidc` (token por usuario) | La API generada recibe `user` y `group` en cada operación sobre tareas (como el `?user=` de hoy) o los toma del token (OIDC; API de tareas protegida en la 10.2) |
| Métricas | Extensión Prometheus de KIE Server (mejora 17) | Complementos de monitorización (Micrometer/Prometheus) y trazas OpenTelemetry del propio motor |
| Administración | Business Central (instancias, tareas, errores) | Management Console y Task Console, que dependen de Data Index |
| Instancias en curso | — | No hay migración de instancias de jBPM 7 a Apache KIE: o terminan en el motor antiguo o se vuelven a crear |

## Esfuerzo y riesgos

Estimación orientativa para el prototipo, con la CI y el E2E como hoy: **varias semanas de trabajo**.

| Bloque | Tamaño |
|---|---|
| Servicio de procesos (BPMN, mensajería, persistencia JDBC, seguridad, imagen, Compose) | M |
| Temporizadores persistentes con Jobs Service, o servicio de procesos en Quarkus con arquitectura compacta | M |
| app-web: cliente nuevo, identificadores UUID (migraciones de las dos apps), tareas, eventos | M–L |
| Panel de indicadores sobre Data Index | S–M |
| Scripts de despliegue y verificación, checklist E2E, documentación | M |

Riesgos:

- **Madurez.** El proyecto sigue en incubación, y la documentación de compatibilidad BPMN es incompleta. Este
  estudio encontró tres diferencias que solo aparecen al compilar o ejecutar el proceso, una de ellas un fallo
  del generador de código.
- **Comportamiento distinto aunque compile.** Por ejemplo, el caso cerrado queda abortado y no completado, y eso
  cambia cómo lo muestra app-web y cómo lo cuentan las métricas.
- **Desfase de plataforma.** Apache KIE 10.2 va un salto de versión de Spring Boot por detrás de las apps.
- **Despliegue más complejo.** En Spring Boot sin arquitectura compacta, los temporizadores persistentes exigen
  un Jobs Service, y la consola de administración, el Data Index.

## Recomendación

- **Seguir con jBPM 7.73** en el prototipo: estable, verificado de principio a fin en la CI y documentado.
- **Volver a evaluarlo** cuando se cumpla al menos una de estas condiciones:
  - Apache KIE se gradúa o publica una versión sobre Spring Boot 4;
  - se corrige el `scope="process"` del fin «terminate»
    ([#2429](https://github.com/apache/incubator-kie-issues/issues/2429), con un proceso mínimo que lo reproduce);
  - el proyecto decide pasar el servicio de procesos a Quarkus, donde la arquitectura compacta resuelve los
    temporizadores y el Data Index en un único servicio.
- **Preparación sin coste para el prototipo:**
  - mantener `ClienteKie` como única puerta al motor;
  - el cambio 2 (señal referida por su nombre) ya está en el BPMN del proyecto;
  - repetir [`prueba/`](prueba) con cada versión nueva de Apache KIE.

## Fuentes

- Anuncio de Apache KIE 10.2.0: <https://kie.apache.org/blog/kie_10_2_0_release/>
- Historia del proyecto: <https://kie.apache.org/about/history/>
- Estado en la incubadora: <https://incubator.apache.org/projects/kie.html>
- Documentación de Kogito 10.2: <https://kie.apache.org/docs/10.2.x/kogito/>
- Ejemplos oficiales (rama 10.2.x): <https://github.com/apache/incubator-kie-kogito-examples/tree/10.2.x/kogito-springboot-examples>
  (`process-usertasks-springboot`, `process-kafka-quickstart-springboot`)
- Código del motor (rama 10.2.x): <https://github.com/apache/incubator-kie-kogito-runtimes/tree/10.2.x>
  (`jbpm/jbpm-bpmn2/.../xml/EndEventHandler.java`, `jbpm/jbpm-flow-builder/.../canonical/EndNodeVisitor.java`,
  `jbpm/jbpm-bpmn2/.../xml/StartEventHandler.java`, `jbpm/jbpm-flow-builder/.../canonical/AbstractNodeVisitor.java`)
- Arquitectura compacta y Jobs Service (README del Jobs Service):
  <https://apache.googlesource.com/incubator-kie-kogito-apps/+/refs/tags/10.0.999-20250406/jobs-service>
  (*«At present jobs only supports quarkus runtimes in compact architecture»*)
