package es.prescripcionejercicio.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.KieException;

/** Estado de una instancia del proceso en KIE Server, para decidir si sus datos de contacto siguen siendo necesarios. */
@Component
public class EstadoProcesos {

    public enum Estado {
        EN_CURSO("En curso"),
        COMPLETADO("Completado"),
        CANCELADO("Cancelado"),
        /** KIE Server ya no lo conoce (404). */
        NO_EXISTE("No existe en KIE Server"),
        /** KIE Server respondió con un error para esta instancia. */
        SIN_RESPUESTA("Sin respuesta de KIE Server"),
        /** KIE Server no está disponible. */
        SIN_CONEXION("KIE Server no disponible");

        private final String texto;

        Estado(String texto) {
            this.texto = texto;
        }

        public String getTexto() {
            return texto;
        }

        public boolean terminado() {
            return this == COMPLETADO || this == CANCELADO || this == NO_EXISTE;
        }

        public boolean desconocido() {
            return this == SIN_RESPUESTA || this == SIN_CONEXION;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(EstadoProcesos.class);

    private final ClienteKie kie;

    public EstadoProcesos(ClienteKie kie) {
        this.kie = kie;
    }

    public Estado de(Long processInstanceId) {
        try {
            Integer estado = kie.instancia(processInstanceId).estado();
            if (estado == null) {
                return Estado.SIN_RESPUESTA;
            }
            return switch (estado) {
                case InstanciaProceso.COMPLETADA -> Estado.COMPLETADO;
                case InstanciaProceso.CANCELADA -> Estado.CANCELADO;
                default -> Estado.EN_CURSO;   // pendiente, activa o suspendida
            };
        } catch (KieException e) {
            if (e.noEncontrado()) {
                return Estado.NO_EXISTE;
            }
            if (e.getCodigo() != null) {
                log.warn("KIE Server no informó del proceso {}: {}", processInstanceId, e.getMessage());
                return Estado.SIN_RESPUESTA;
            }
            log.warn("KIE Server no disponible al consultar el proceso {}: {}", processInstanceId, e.getMessage());
            return Estado.SIN_CONEXION;
        } catch (RuntimeException e) {
            log.warn("Error al consultar el proceso {} en KIE Server: {}", processInstanceId, e.getMessage());
            return Estado.SIN_CONEXION;
        }
    }
}
