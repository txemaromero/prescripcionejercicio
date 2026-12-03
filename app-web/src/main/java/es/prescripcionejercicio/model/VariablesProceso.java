package es.prescripcionejercicio.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;

/**
 * Variables de una instancia leídas con getProcessInstanceVariables(). Según el marshaller, cada
 * valor puede llegar como objeto del modelo o como LinkedHashMap, con los tipos del kjar envueltos
 * en {"es.prescripcionejercicio.Clase": valor} (también los enums anidados); se convierten al modelo Java con ObjectMapper.
 */
public class VariablesProceso {

    private static final String PAQUETE_MODELO = "es.prescripcionejercicio.";

    private final Map<String, Object> valores;
    private final ObjectMapper objectMapper;

    public VariablesProceso(Map<String, Object> valores, ObjectMapper objectMapper) {
        this.valores = valores == null ? Map.of() : valores;
        this.objectMapper = objectMapper;
    }

    /** Devuelve la variable convertida al tipo indicado, o null si no existe. */
    public <T> T get(String nombre, Class<T> tipo) {
        Object valor = valores.get(nombre);
        if (valor == null) {
            return null;
        }
        if (tipo.isInstance(valor)) {
            return tipo.cast(valor);
        }
        return objectMapper.convertValue(desenvolver(valor), tipo);
    }

    /** Variable convertida o, si no existe, una instancia nueva (formularios vacíos). */
    public <T> T getOrNew(String nombre, Class<T> tipo) {
        T valor = get(nombre, tipo);
        if (valor != null) {
            return valor;
        }
        try {
            return tipo.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No se puede instanciar " + tipo.getName(), e);
        }
    }

    /** Quita recursivamente los envoltorios {"es.prescripcionejercicio.Clase": valor} que añade el marshaller de KIE. */
    private static Object desenvolver(Object valor) {
        if (valor instanceof Map<?, ?> mapa) {
            if (mapa.size() == 1) {
                Object clave = mapa.keySet().iterator().next();
                if (clave instanceof String texto && texto.startsWith(PAQUETE_MODELO)) {
                    return desenvolver(mapa.get(clave));
                }
            }
            Map<Object, Object> limpio = new LinkedHashMap<>();
            mapa.forEach((clave, contenido) -> limpio.put(clave, desenvolver(contenido)));
            return limpio;
        }
        if (valor instanceof List<?> lista) {
            List<Object> limpia = new ArrayList<>();
            lista.forEach(elemento -> limpia.add(desenvolver(elemento)));
            return limpia;
        }
        return valor;
    }
}
