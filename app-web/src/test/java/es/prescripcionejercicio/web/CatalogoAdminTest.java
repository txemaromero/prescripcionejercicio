package es.prescripcionejercicio.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.TipoEjercicio;
import es.prescripcionejercicio.model.ReglasFormularios.DatosEjercicio;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.TipoEjercicioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.7: administración del catálogo. Cada prueba se revierte (el catálogo inicial no cambia). */
@Transactional
class CatalogoAdminTest extends PruebaWebBase {

    @Autowired
    private EjercicioRepository ejercicioRepository;

    @Autowired
    private TipoEjercicioRepository tipoEjercicioRepository;

    private TipoEjercicio tipo(String nombre) {
        return tipoEjercicioRepository.findAll().stream().filter(t -> t.getNombre().equals(nombre)).findFirst()
                .orElseThrow();
    }

    private Ejercicio ejercicio(String nombre) {
        return ejercicioRepository.findAll().stream().filter(e -> e.getNombre().equals(nombre)).findFirst()
                .orElseThrow();
    }

    @Test
    void admin_veElCatalogoCompletoConSusFormularios() throws Exception {
        mockMvc.perform(get("/admin/catalogo").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Tipos de ejercicio"), containsString("value=\"Movilidad\""),
                        containsString("2 ejercicio(s) de este tipo"),
                        containsString("value=\"Movilidad de cadera\""), containsString("value=\"Bicicleta estática\""),
                        containsString("Nuevo ejercicio"), containsString("<option value=\"Intermedio\">"))));

        mockMvc.perform(get("/admin").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("href=\"/admin/catalogo\"")));
    }

    @Test
    void soloElAdministradorGestionaElCatalogo() throws Exception {
        mockMvc.perform(get("/admin/catalogo").with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("fisio2").roles("FISIO2"))
                        .param("nombre", "Plancha frontal").param("tipoId", String.valueOf(tipo("Fuerza").getId())))
                .andExpect(status().isForbidden());
        assertThat(ejercicioRepository.existsByNombreIgnoreCase("Plancha frontal")).isFalse();
    }

    @Test
    void nuevoEjercicioActivo_seOfreceAlDisenarEntrenamientos() throws Exception {
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "  Plancha frontal ")
                        .param("descripcion", "Mantener la posición de plancha con apoyo de antebrazos.")
                        .param("nivel", "Intermedio")
                        .param("material", "Esterilla")
                        .param("tipoId", String.valueOf(tipo("Fuerza").getId()))
                        .param("activo", "true"))
                .andExpect(redirectedUrl("/admin/catalogo"))
                .andExpect(flash().attribute("mensaje", "Ejercicio «Plancha frontal» añadido al catálogo."));

        Ejercicio creado = ejercicio("Plancha frontal");
        assertThat(creado.isActivo()).isTrue();
        assertThat(creado.getTipoEjercicio().getNombre()).isEqualTo("Fuerza");
        assertThat(ejercicioRepository.findByActivoTrue()).extracting(Ejercicio::getNombre).contains("Plancha frontal");
    }

    @Test
    void datosNoValidos_seRechazanConservandoLoEscrito() throws Exception {
        Long fuerza = tipo("Fuerza").getId();
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "movilidad DE cadera").param("tipoId", String.valueOf(fuerza)))
                .andExpect(redirectedUrl("/admin/catalogo#nuevo-ejercicio"))
                .andExpect(flash().attribute("error", "Ya existe un ejercicio llamado «movilidad DE cadera»."))
                .andExpect(flash().attributeExists("nuevoEjercicio"));
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "   ").param("tipoId", String.valueOf(fuerza)))
                .andExpect(flash().attribute("error", "El nombre del ejercicio es obligatorio."));
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Plancha lateral"))
                .andExpect(flash().attribute("error", "Selecciona el tipo de ejercicio."));
        mockMvc.perform(post("/admin/catalogo/ejercicios").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Plancha lateral").param("tipoId", "999999"))
                .andExpect(flash().attribute("error", "El tipo de ejercicio seleccionado no existe."));
        assertThat(ejercicioRepository.existsByNombreIgnoreCase("Plancha lateral")).isFalse();

        // El formulario de alta vuelve con lo que se había escrito
        mockMvc.perform(get("/admin/catalogo").with(user("admin").roles("ADMIN"))
                        .flashAttr("nuevoEjercicio", new DatosEjercicio("Plancha lateral", null, "Avanzado", null, fuerza, false))
                        .flashAttr("error", "Selecciona el tipo de ejercicio."))
                .andExpect(content().string(allOf(
                        containsString("value=\"Plancha lateral\""), containsString("value=\"Avanzado\""),
                        containsString("Selecciona el tipo de ejercicio."),
                        not(containsString("id=\"nuevo-activo\" checked")))));
    }

    @Test
    void desactivarYReactivar_controlaLoQueSeOfreceAlDisenar() throws Exception {
        Ejercicio bicicleta = ejercicio("Bicicleta estática");

        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/activo", bicicleta.getId()).with(csrf())
                        .with(user("admin").roles("ADMIN")).param("activo", "false"))
                .andExpect(redirectedUrl("/admin/catalogo"))
                .andExpect(flash().attribute("mensaje", containsString("desactivado")));
        assertThat(ejercicioRepository.findByActivoTrue()).extracting(Ejercicio::getNombre)
                .doesNotContain("Bicicleta estática");
        mockMvc.perform(get("/admin/catalogo").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("Bicicleta estática (inactivo)")));

        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/activo", bicicleta.getId()).with(csrf())
                        .with(user("admin").roles("ADMIN")).param("activo", "true"))
                .andExpect(flash().attribute("mensaje", containsString("activado")));
        assertThat(ejercicioRepository.findByActivoTrue()).extracting(Ejercicio::getNombre).contains("Bicicleta estática");

        mockMvc.perform(post("/admin/catalogo/ejercicios/999999/activo").with(csrf())
                        .with(user("admin").roles("ADMIN")).param("activo", "false"))
                .andExpect(status().isNotFound());
    }

    @Test
    void modificarEjercicioYTipos() throws Exception {
        Ejercicio marcha = ejercicio("Marcha en línea");
        Long cardio = tipo("Cardio").getId();

        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}", marcha.getId()).with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Marcha en línea con brazos").param("descripcion", "Caminar en línea recta.")
                        .param("nivel", "Intermedio").param("material", "Sin material")
                        .param("tipoId", String.valueOf(cardio)))
                .andExpect(redirectedUrl("/admin/catalogo"));
        Ejercicio modificado = ejercicioRepository.findById(marcha.getId()).orElseThrow();
        assertThat(modificado.getNombre()).isEqualTo("Marcha en línea con brazos");
        assertThat(modificado.getTipoEjercicio().getNombre()).isEqualTo("Cardio");
        // La casilla sin marcar desactiva el ejercicio
        assertThat(modificado.isActivo()).isFalse();

        // Renombrar sin colisionar consigo mismo, y rechazar el nombre de otro
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}", marcha.getId()).with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Caminata suave").param("tipoId", String.valueOf(cardio)))
                .andExpect(redirectedUrl("/admin/catalogo#ejercicio-" + marcha.getId()))
                .andExpect(flash().attribute("error", "Ya existe un ejercicio llamado «Caminata suave»."));

        mockMvc.perform(post("/admin/catalogo/tipos").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Respiración").param("descripcion", "Ejercicios respiratorios."))
                .andExpect(flash().attribute("mensaje", "Tipo de ejercicio «Respiración» creado."));
        assertThat(tipo("Respiración").getDescripcion()).isEqualTo("Ejercicios respiratorios.");
        mockMvc.perform(post("/admin/catalogo/tipos").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "fuerza"))
                .andExpect(flash().attribute("error", "Ya existe un tipo de ejercicio llamado «fuerza»."));
        mockMvc.perform(post("/admin/catalogo/tipos/{id}", cardio).with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("nombre", "Cardiovascular").param("descripcion", "Resistencia aeróbica suave."))
                .andExpect(flash().attribute("mensaje", "Tipo de ejercicio «Cardiovascular» actualizado."));
        assertThat(tipoEjercicioRepository.findById(cardio).orElseThrow().getNombre()).isEqualTo("Cardiovascular");
    }
}
