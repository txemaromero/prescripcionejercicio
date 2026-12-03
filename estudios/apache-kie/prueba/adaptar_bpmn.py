"""Mejora 20: copia del BPMN del proyecto (proceso-bpmn) con los cambios que necesita Apache KIE 10.2 (Kogito).

El BPMN original no se toca: la copia se escribe en src/main/resources de esta prueba (no se versiona).
  1. Contenido de los mensajes. Kogito publica una variable del proceso como dato del CloudEvent de cada evento de
     mensaje lanzado y no admite eventos sin contenido (en jBPM 7 se lanzaban vacíos). Se envía el plazo
     correspondiente (String).
  2. Nombre de la señal. Kogito toma el nombre de la señal del atributo structureRef del elemento <signal>. Ya está
     aplicado en el BPMN del proyecto (sin elemento <signal>; signalRef con el nombre, válido también en jBPM 7):
     aquí solo se comprueba.
  3. Cierre del caso. El generador de código de Kogito no conserva scope="process" del fin «terminate»
     (EndNodeVisitor solo emite terminate(true)): dentro del subproceso de evento solo terminaría el subproceso. El
     cierre lanza la señal CerrarCaso, que inicia un subproceso de evento interruptor a nivel de proceso.
Uso (desde cualquier carpeta): python estudios/apache-kie/prueba/adaptar_bpmn.py
"""
import pathlib
import re

aqui = pathlib.Path(__file__).resolve().parent
origen = aqui.parents[2] / "proceso-bpmn/src/main/resources/es/prescripcionejercicio/PrescripcionEjercicio.bpmn"
destino = aqui / "src/main/resources/es/prescripcionejercicio/PrescripcionEjercicio.bpmn"
t = origen.read_text(encoding="utf-8")

# 1. Contenido de los mensajes lanzados
CONTENIDO = {"RecordatorioCita": ("plazoRecordatorioCita", "_RecordatorioCitaMensajeItem"),
             "TareaVencida": ("plazoTareaVencida", "_TareaVencidaMensajeItem")}


def con_contenido(m):
    bloque = m.group(0)
    evento = re.search(r'id="([^"]+)"', bloque).group(1)
    variable, item = CONTENIDO[re.search(r'messageRef="([^"]+)"', bloque).group(1)]
    entrada = evento + "_InputX"
    datos = ('<bpmn2:dataInput id="%s" drools:dtype="String" itemSubjectRef="%s" name="event"/>'
             '<bpmn2:dataInputAssociation><bpmn2:sourceRef>%s</bpmn2:sourceRef>'
             '<bpmn2:targetRef>%s</bpmn2:targetRef></bpmn2:dataInputAssociation>'
             '<bpmn2:inputSet><bpmn2:dataInputRefs>%s</bpmn2:dataInputRefs></bpmn2:inputSet>'
             ) % (entrada, item, variable, entrada, entrada)
    return bloque.replace("<bpmn2:messageEventDefinition", datos + "<bpmn2:messageEventDefinition", 1)


t, mensajes = re.subn(r'<bpmn2:intermediateThrowEvent .*?</bpmn2:intermediateThrowEvent>', con_contenido, t,
                      flags=re.S)

# 2. Señal referida por su nombre (ya en el original)
senales = len(re.findall(r'<bpmn2:signal\b', t))

# 3. Cierre del caso con una señal y un subproceso de evento interruptor
t, cierres = re.subn(r'<bpmn2:terminateEventDefinition id="_FinCasoCerradoTerminate" scope="process"/>',
                     '<bpmn2:signalEventDefinition id="_FinCasoCerradoSenal" signalRef="CerrarCaso"/>', t)
t = t.replace("  </bpmn2:process>", """    <bpmn2:subProcess id="SubprocesoCierre" name="Cierre del caso" triggeredByEvent="true">
      <bpmn2:startEvent id="InicioCierre" name="Cierre del caso" isInterrupting="true">
        <bpmn2:outgoing>FlujoCierreFin</bpmn2:outgoing>
        <bpmn2:signalEventDefinition id="_InicioCierreSenal" signalRef="CerrarCaso"/>
      </bpmn2:startEvent>
      <bpmn2:endEvent id="FinCierre" name="Caso cerrado">
        <bpmn2:incoming>FlujoCierreFin</bpmn2:incoming>
      </bpmn2:endEvent>
      <bpmn2:sequenceFlow id="FlujoCierreFin" sourceRef="InicioCierre" targetRef="FinCierre"/>
    </bpmn2:subProcess>
  </bpmn2:process>""", 1)

if (mensajes, senales, cierres) != (3, 0, 1):
    raise SystemExit("El BPMN ha cambiado: mensajes=%d, elementos <signal>=%d, cierres=%d" % (mensajes, senales, cierres))
destino.parent.mkdir(parents=True, exist_ok=True)
destino.write_text(t, encoding="utf-8", newline="\n")
print("BPMN adaptado en", destino.relative_to(aqui))
