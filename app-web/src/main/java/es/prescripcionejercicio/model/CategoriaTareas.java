package es.prescripcionejercicio.model;

import java.util.List;

/** Grupo de tareas de un mismo tipo en tasks.html. */
public class CategoriaTareas {

    private final TipoTarea tipo;
    private final List<TaskView> tareas;

    public CategoriaTareas(TipoTarea tipo, List<TaskView> tareas) {
        this.tipo = tipo;
        this.tareas = tareas;
    }

    public String getTitulo() {
        return tipo.getCategoria();
    }

    public String getMensajeVacio() {
        return tipo.getMensajeVacio();
    }

    public List<TaskView> getTareas() {
        return tareas;
    }

    public boolean isVacia() {
        return tareas.isEmpty();
    }
}
