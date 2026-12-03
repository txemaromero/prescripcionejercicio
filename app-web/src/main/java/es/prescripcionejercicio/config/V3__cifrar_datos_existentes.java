package es.prescripcionejercicio.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

import es.prescripcionejercicio.service.Cifrador;

/**
 * Migración Flyway V3 (Java, porque necesita la clave): cifra los datos personales de las notificaciones guardadas
 * antes del cifrado y calcula la huella de su email. Idempotente: los valores ya cifrados («v1:») no se tocan.
 */
@Component
public class V3__cifrar_datos_existentes extends BaseJavaMigration {

    private final Cifrador cifrador;

    public V3__cifrar_datos_existentes(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @Override
    public void migrate(Context contexto) throws Exception {
        Connection conexion = contexto.getConnection();
        try (Statement consulta = conexion.createStatement();
             ResultSet filas = consulta.executeQuery("select id, nombre_paciente, apellidos_paciente, email_destino,"
                     + " observaciones_cita from email_envio");
             PreparedStatement actualizar = conexion.prepareStatement("update email_envio set nombre_paciente = ?,"
                     + " apellidos_paciente = ?, email_destino = ?, observaciones_cita = ?, email_hash = ? where id = ?")) {
            while (filas.next()) {
                String email = filas.getString("email_destino");
                actualizar.setString(1, cifrar(filas.getString("nombre_paciente")));
                actualizar.setString(2, cifrar(filas.getString("apellidos_paciente")));
                actualizar.setString(3, cifrar(email));
                actualizar.setString(4, cifrar(filas.getString("observaciones_cita")));
                actualizar.setString(5, cifrador.huella(cifrador.descifrar(email)));
                actualizar.setLong(6, filas.getLong("id"));
                actualizar.addBatch();
            }
            actualizar.executeBatch();
        }
    }

    private String cifrar(String valor) {
        return valor == null || valor.startsWith(Cifrador.PREFIJO) ? valor : cifrador.cifrar(valor);
    }
}
