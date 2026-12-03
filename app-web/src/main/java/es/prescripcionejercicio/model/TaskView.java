package es.prescripcionejercicio.model;

/** Tarea de KIE Server preparada para mostrarse en las vistas. */
public class TaskView {

    private final Long id;
    private final TipoTarea tipo;
    private final String estado;
    private final Long processInstanceId;
    private final String nombrePaciente;
    private final String apellidosPaciente;
    private final String urlAbrir;

    public TaskView(Long id, TipoTarea tipo, String estado, Long processInstanceId,
                    String nombrePaciente, String apellidosPaciente, String urlAbrir) {
        this.id = id;
        this.tipo = tipo;
        this.estado = estado;
        this.processInstanceId = processInstanceId;
        this.nombrePaciente = nombrePaciente;
        this.apellidosPaciente = apellidosPaciente;
        this.urlAbrir = urlAbrir;
    }

    public Long getId() {
        return id;
    }

    public TipoTarea getTipo() {
        return tipo;
    }

    /** Nombre visible de la tarea. */
    public String getNombre() {
        return tipo.getNombreVisible();
    }

    /** Estado de KIE (Ready, Reserved, InProgress...). */
    public String getEstado() {
        return estado;
    }

    public String getEstadoLegible() {
        if (estado == null) {
            return "Desconocido";
        }
        return switch (estado) {
            case "Ready" -> "Pendiente";
            case "Reserved" -> "Reservada";
            case "InProgress" -> "En curso";
            case "Completed" -> "Completada";
            default -> estado;
        };
    }

    public Long getProcessInstanceId() {
        return processInstanceId;
    }

    public String getNombrePaciente() {
        return nombrePaciente;
    }

    public String getApellidosPaciente() {
        return apellidosPaciente;
    }

    public String getPaciente() {
        if (apellidosPaciente == null || apellidosPaciente.isBlank()) {
            return nombrePaciente;
        }
        return nombrePaciente + " " + apellidosPaciente;
    }

    public String getUrlAbrir() {
        return urlAbrir;
    }
}
