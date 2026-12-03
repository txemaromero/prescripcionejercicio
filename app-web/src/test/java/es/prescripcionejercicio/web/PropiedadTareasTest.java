package es.prescripcionejercicio.web;

import java.util.Map;

import org.junit.jupiter.api.Test;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.1: solo el propietario actual o, si está libre, un propietario potencial puede abrir o completar. */
class PropiedadTareasTest extends PruebaWebBase {

    @Test
    void medicoNoPuedeAbrirUnaTareaDeFisio1AunqueUseSuPropioPrefijo() throws Exception {
        when(clienteKie.tarea(50L))
                .thenReturn(instancia(50, "PrescripcionFisica", "Prescripción física", "Ready", 90));

        mockMvc.perform(get("/medico/tasks/50").with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());

        verify(clienteKie, never()).reclamar(anyLong(), anyString());
        verify(clienteKie, never()).iniciar(anyLong(), anyString());
    }

    @Test
    void tareaReclamadaPorOtroProfesional_noPuedeAbrirlaNiElAdmin() throws Exception {
        when(clienteKie.tarea(51L))
                .thenReturn(instancia(51, "SeguimientoFisio", "Seguimiento fisioterapéutico", "InProgress", 91, "fisio1"));

        mockMvc.perform(get("/admin/tasks/51").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void propietarioActual_puedeReabrirSuTarea() throws Exception {
        when(clienteKie.tarea(52L))
                .thenReturn(instancia(52, "SeguimientoMedico", "Seguimiento médico", "InProgress", 92, "medico"));
        when(clienteKie.variables(92L))
                .thenReturn(Map.of("evaluacionMedica", DatosPrueba.evaluacionMedica(true)));

        mockMvc.perform(get("/medico/tasks/52").with(user("medico").roles("MEDICO")))
                .andExpect(status().isOk());
    }

    @Test
    void envioDeFormularioSobreTareaAjena_noSeCompleta() throws Exception {
        when(clienteKie.tarea(53L))
                .thenReturn(instancia(53, "SeguimientoMedico", "Seguimiento médico", "InProgress", 93, "admin"));

        mockMvc.perform(post("/medico/tasks/53/seguimiento-medico").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("evolucionClinica", "Estable").param("necesitaContinuar", "false"))
                .andExpect(status().isForbidden());

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }
}
