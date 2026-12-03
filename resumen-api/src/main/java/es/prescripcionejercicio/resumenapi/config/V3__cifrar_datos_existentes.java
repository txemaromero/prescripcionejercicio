package es.prescripcionejercicio.resumenapi.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

import es.prescripcionejercicio.resumenapi.service.Cifrador;

/**
 * Migración Flyway V3 (Java, porque necesita la clave): cifra los datos del paciente y del plan de los resúmenes
 * guardados antes del cifrado y calcula la huella de su email. Idempotente: los valores ya cifrados no se tocan.
 */
@Component
public class V3__cifrar_datos_existentes extends BaseJavaMigration {

    private static final String[] COLUMNAS = {"nombre_paciente", "apellidos_paciente", "email_paciente",
            "nombre_plan", "indicaciones_generales", "observaciones_entrenador", "ejercicios_seleccionados"};

    private final Cifrador cifrador;

    public V3__cifrar_datos_existentes(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @Override
    public void migrate(Context contexto) throws Exception {
        Connection conexion = contexto.getConnection();
        String columnas = String.join(", ", COLUMNAS);
        String asignaciones = String.join(" = ?, ", COLUMNAS) + " = ?";
        try (Statement consulta = conexion.createStatement();
             ResultSet filas = consulta.executeQuery("select id, " + columnas + " from resumen_entrenamiento");
             PreparedStatement actualizar = conexion.prepareStatement("update resumen_entrenamiento set "
                     + asignaciones + ", email_hash = ? where id = ?")) {
            while (filas.next()) {
                for (int i = 0; i < COLUMNAS.length; i++) {
                    actualizar.setString(i + 1, cifrar(filas.getString(COLUMNAS[i])));
                }
                actualizar.setString(COLUMNAS.length + 1,
                        cifrador.huella(cifrador.descifrar(filas.getString("email_paciente"))));
                actualizar.setLong(COLUMNAS.length + 2, filas.getLong("id"));
                actualizar.addBatch();
            }
            actualizar.executeBatch();
        }
    }

    private String cifrar(String valor) {
        return valor == null || valor.startsWith(Cifrador.PREFIJO) ? valor : cifrador.cifrar(valor);
    }
}
